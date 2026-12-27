package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.notification.api.LatePaymentEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.LatePaymentBook.LatePayment;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settles a payment that Razorpay captured when its order could no longer take it (#144): the order is confirmed with
 * it on new stock, or the whole payment goes back, exactly once
 * (docs/design/low-level/issue-144-late-payment-capture.md).
 *
 * <p>The listener of {@code PaymentCaptured} calls it when {@link PaidOrders#confirm} could not confirm the order, and
 * runs again until it succeeds. Each step can be repeated, and a repeat changes nothing that was done: one delivery
 * at a time holds the claim on a payment, the units that it held are written down at once, and its decision is written
 * once, under the order's lock, before anything follows it.
 */
@Component
class LatePayments {

  private static final Logger LOG = LoggerFactory.getLogger(LatePayments.class);

  /** How long one delivery holds the claim on a payment: longer than settling it lasts. */
  static final Duration LEASE = Duration.ofMinutes(5);

  /** How long new units are held before they are committed, the most that inventory allows. */
  static final int HOLD_MINUTES = 60;

  /** Why a waiting order that a late payment found no stock for is cancelled, as its history says. */
  static final String NO_STOCK_LEFT = "The payment came after the order's stock went back, and none was left.";

  private final OrderBook book;
  private final LatePaymentBook late;
  private final StatusHistory history;
  private final OrderStates states;
  private final InventoryApi inventory;
  private final PaymentApi payments;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;
  private final Clock clock;
  private final TransactionTemplate transaction;

  LatePayments(
      OrderBook book,
      LatePaymentBook late,
      StatusHistory history,
      OrderStates states,
      InventoryApi inventory,
      PaymentApi payments,
      ShoppersApi shoppers,
      NotificationApi notification,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.late = late;
    this.history = history;
    this.states = states;
    this.inventory = inventory;
    this.payments = payments;
    this.shoppers = shoppers;
    this.notification = notification;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Keeps the payment with its order, or gives it back. Call it with no transaction open, because it calls inventory,
   * payment, identity and notification.
   *
   * @throws IllegalStateException when another delivery has the claim on the payment, or another attempt of the order
   *     holds stock at this moment: the event is tried again
   */
  void settle(PaymentCaptured captured) {
    OrderId id = captured.order();
    UUID payment = captured.payment();
    LateOrder order =
        book.late(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its payment"));
    if (!order.total().equals(captured.amount())) {
      // Payment captures only the order's total (#139). Another amount is never kept and never guessed at.
      LOG.atError()
          .addKeyValue("event", "late_payment_does_not_fit")
          .addKeyValue("orderId", id.value())
          .addKeyValue("paymentId", payment)
          .log("a payment of another amount than its order's total reached the order");
      return;
    }
    if (confirmedBy(id, payment)) {
      return;
    }
    // As the database keeps it, so that the claim can be given back by its end.
    Instant until = clock.instant().plus(LEASE).truncatedTo(ChronoUnit.MICROS);
    LatePayment row = claimed(payment, id, until);
    if (row.decision() == null) {
      Optional<LatePayment> decided;
      try {
        LateRule.Stock stock =
            LateRule.needsItsShopper(order) && shopperIsGone(id)
                ? LateRule.Stock.NOBODY_WAITS
                : holdStock(payment, id, order);
        decided = decide(captured, stock);
      } catch (RuntimeException failed) {
        // A delivery that fails gives its claim back, so that the next one goes on at once. A crash leaves it to end.
        late.giveUp(payment, until);
        throw failed;
      }
      if (decided.isEmpty()) {
        giveBack(id, late.find(payment).map(LatePayment::reservation).orElse(null));
        return;
      }
      row = decided.get();
    }
    follow(captured, row);
  }

  private boolean shopperIsGone(OrderId id) {
    ShownOrder order = book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value()));
    return shoppers.contactOf(order.shopper()) == null;
  }

  /** The payment that confirmed the order is its own, never a late one. */
  private boolean confirmedBy(OrderId order, UUID payment) {
    return history.moveWith(order, payment).isPresent();
  }

  /** Step 1: the payment's row, claimed by this delivery until {@code until} while it is not decided. */
  private LatePayment claimed(UUID payment, OrderId order, Instant until) {
    late.open(payment, order);
    boolean mine = late.claim(payment, clock.instant(), until);
    LatePayment row = late.find(payment).orElseThrow(() -> new IllegalStateException("no row of " + payment));
    if (row.decision() == null && !mine) {
      busy(order, payment, "another delivery of the payment settles it");
      throw new IllegalStateException("payment " + payment + " is settled by another delivery");
    }
    return row;
  }

  /**
   * Step 2: new units for an order that may still take the payment, held and committed before the order moves, so
   * that the shop never confirms units that are not held. Inventory decides who gets the last unit, under its own
   * lock.
   */
  private LateRule.Stock holdStock(UUID payment, OrderId id, LateOrder order) {
    if (!LateRule.triesStock(order)) {
      return LateRule.Stock.NOT_TRIED;
    }
    if (order.status() == OrderStatus.CANCELLED) {
      // As the expiry's own listener does (#142): the old units go back first, or they would keep the new ones out.
      inventory.release(order.reservation());
    }
    List<ReserveStock.Line> lines =
        book.unitsOf(id).stream().map(units -> new ReserveStock.Line(units.sku(), units.quantity())).toList();
    Reservation held;
    try {
      held = inventory.reserve(new ReserveStock(stockKeyOf(payment), id, lines, HOLD_MINUTES));
    } catch (ServiceException refused) {
      if ("order_holds_stock".equals(refused.errorCode().code())) {
        busy(id, payment, "another attempt of the order holds stock");
      }
      throw refused;
    }
    if (held.outcome() == ReservationOutcome.OUT_OF_STOCK) {
      return LateRule.Stock.NONE;
    }
    ReservationId units = Objects.requireNonNull(held.id());
    // Written down before anything else, so that whatever happens next, these units go back if the payment does.
    if (!late.heldStock(payment, units)) {
      throw new IllegalStateException("payment " + payment + " was decided by another delivery meanwhile");
    }
    // Units that went back meanwhile, which the key finds again after a stop of more than 75 minutes, are not
    // committed: inventory refuses, and they count as no stock.
    return inventory.commit(units).outcome() == MoveOutcome.DONE ? LateRule.Stock.HELD : LateRule.Stock.NONE;
  }

  /**
   * Step 3: the decision, written once under the order's lock, with what it does to the order in the same
   * transaction. A refusal of the move rolls it all back.
   *
   * @return the payment as decided, or nothing when this payment turned out to be the one that confirmed the order
   */
  private Optional<LatePayment> decide(PaymentCaptured captured, LateRule.Stock stock) {
    OrderId id = captured.order();
    UUID payment = captured.payment();
    return Objects.requireNonNull(
        transaction.execute(
            open -> {
              LateOrder order =
                  book.holdLate(id).orElseThrow(() -> new IllegalStateException("no order " + id.value()));
              LatePayment row =
                  late.find(payment).orElseThrow(() -> new IllegalStateException("no row of " + payment));
              if (row.decision() != null) {
                // Another delivery, whose claim this one outlasted, decided first.
                return Optional.of(row);
              }
              if (confirmedBy(id, payment)) {
                return Optional.<LatePayment>empty();
              }
              LateDecision decision = LateRule.decide(order, stock);
              Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
              if (!late.decide(payment, decision, at)) {
                throw new IllegalStateException("payment " + payment + " was decided twice");
              }
              if (decision.keeps()) {
                keep(id, order.status(), Objects.requireNonNull(row.reservation()), payment);
              } else if (decision == LateDecision.OUT_OF_STOCK && order.status() == OrderStatus.PENDING_PAYMENT) {
                // The money is taken, and the order never gets stock: it ends now rather than wait for ever.
                book.markCaptured(id);
                states.move(
                    new Move(
                        id,
                        OrderStatus.PENDING_PAYMENT,
                        OrderStatus.CANCELLED,
                        Mover.shop(),
                        NO_STOCK_LEFT,
                        moveKeyOf(payment)));
              }
              return Optional.of(new LatePayment(payment, id, row.reservation(), decision));
            }));
  }

  /** The order holds the new units, its money is taken, and it is confirmed, from where it stood. */
  private void keep(OrderId id, OrderStatus from, ReservationId units, UUID payment) {
    if (!book.revive(id, units)) {
      throw new IllegalStateException("order " + id.value() + " cannot take its late payment");
    }
    states.move(new Move(id, from, OrderStatus.CONFIRMED, Mover.shop(), null, moveKeyOf(payment)));
    LOG.atInfo()
        .addKeyValue("event", "late_payment_kept")
        .addKeyValue("orderId", id.value())
        .addKeyValue("paymentId", payment)
        .addKeyValue("from", from.name())
        .log("a late payment confirmed its order on new stock");
  }

  /** Step 5: what follows the decision, also when an earlier delivery made it. */
  private void follow(PaymentCaptured captured, LatePayment row) {
    LateDecision decision = Objects.requireNonNull(row.decision());
    if (decision.keeps()) {
      // The move announced the order as confirmed, and its listener writes "We have your payment".
      return;
    }
    OrderId id = captured.order();
    UUID payment = captured.payment();
    giveBack(id, row.reservation());
    RefundAnswer answer =
        payments.refund(
            new RefundPayment(id, payment, captured.amount(), decision.refundReason(), refundKeyOf(payment)));
    switch (answer.outcome()) {
      case ASKED -> {
        LOG.atInfo()
            .addKeyValue("event", "late_payment_refunded")
            .addKeyValue("orderId", id.value())
            .addKeyValue("paymentId", payment)
            .addKeyValue("decision", decision.name())
            .log("a late payment goes back");
        ShownOrder order =
            book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value()));
        Contact shopper = shoppers.contactOf(order.shopper());
        if (shopper == null) {
          return;
        }
        notification.send(
            "order.late_payment/" + payment,
            shopper.email(),
            new LatePaymentEmail(order.number(), order.page(), captured.amount(), decision.why()));
      }
      case TOO_MUCH ->
          // A shopper's cancel refunded this payment already (#137), and its email told it.
          LOG.atInfo()
              .addKeyValue("event", "late_payment_refunded_already")
              .addKeyValue("orderId", id.value())
              .addKeyValue("paymentId", payment)
              .log("the money of a late payment goes back already");
      case NOT_CAPTURED, KEY_USED ->
          LOG.atError()
              .addKeyValue("event", "late_payment_not_refunded")
              .addKeyValue("orderId", id.value())
              .addKeyValue("paymentId", payment)
              .addKeyValue("outcome", answer.outcome().name())
              .log("a late payment that should go back cannot be refunded");
    }
  }

  /** The units that a payment held go back when the payment is not kept. Released ones are back already. */
  private void giveBack(OrderId order, @Nullable ReservationId units) {
    if (units == null) {
      return;
    }
    ReservationMove back = inventory.release(units);
    if (back.outcome() == MoveOutcome.NOT_ALLOWED && back.status() != ReservationStatus.RELEASED) {
      LOG.atError()
          .addKeyValue("event", "late_payment_stock_kept")
          .addKeyValue("orderId", order.value())
          .addKeyValue("reservationId", units.value())
          .addKeyValue("status", back.status().name())
          .log("the units of a late payment that goes back cannot go back");
    }
  }

  private static void busy(OrderId order, UUID payment, String why) {
    LOG.atWarn()
        .addKeyValue("event", "late_payment_busy")
        .addKeyValue("orderId", order.value())
        .addKeyValue("paymentId", payment)
        .addKeyValue("why", why)
        .log("a late payment waits, and is tried again");
  }

  /** The key of the units that the payment holds: the same for every delivery of it. */
  static UUID stockKeyOf(UUID payment) {
    return nameOf("order.late_payment.stock/" + payment);
  }

  /** The key of the move that the payment makes: never the attempt's own, which {@link PaidOrders} uses. */
  static UUID moveKeyOf(UUID payment) {
    return nameOf("order.late_payment/" + payment);
  }

  /** The key of the refund of the payment. */
  static UUID refundKeyOf(UUID payment) {
    return nameOf("order.late_payment.refund/" + payment);
  }

  private static UUID nameOf(String name) {
    return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
  }
}
