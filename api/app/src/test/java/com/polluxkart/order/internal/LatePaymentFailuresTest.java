package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Late.Open;
import com.polluxkart.order.internal.Late.Settled;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Payments that come late (#144) when something fails or stops in the middle of settling one: the next delivery of
 * its event ends where the first would have, with the same units, the same refund and one email, and nothing of a
 * decision that was rolled back stays. The ids are those of docs/design/test/issue-144-late-payment-capture.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
@Import(LatePaymentFailuresTest.Doubles.class)
class LatePaymentFailuresTest {

  /** How many of the next reservations and commits inventory refuses, as if its database were away. */
  static final AtomicInteger RESERVE_FAULTS = new AtomicInteger();

  static final AtomicInteger COMMIT_FAULTS = new AtomicInteger();

  static final AtomicInteger RELEASE_FAULTS = new AtomicInteger();

  /** How many of the next refunds of a late or second payment payment refuses. */
  static final AtomicInteger REFUND_FAULTS = new AtomicInteger();

  /** What happens just before inventory's next commit of other units than these, once. */
  static final AtomicReference<Runnable> BEFORE_COMMIT = new AtomicReference<>();

  static final AtomicReference<ReservationId> NOT_BEFORE = new AtomicReference<>();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InventoryApi inventory;
  @Autowired private FailedEventPublications failed;

  private Late late;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperInLucknowAndAJobThatTookWhatOthersLeft() {
    late = new Late(shop, people, port);
    cancelling = late.cancelling;
    shopper = late.shopper();
    late.expiring.takeWhatOthersLeft();
  }

  @AfterEach
  void mended() {
    RESERVE_FAULTS.set(0);
    COMMIT_FAULTS.set(0);
    RELEASE_FAULTS.set(0);
    REFUND_FAULTS.set(0);
    BEFORE_COMMIT.set(null);
    NOT_BEFORE.set(null);
    late.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** F1: the units are held and written down, and the delivery stops before the decision: the next one holds no more. */
  @Test
  void aStopAfterTheStockIsHeldHoldsNothingTwice() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    int free = cancelling.free();
    COMMIT_FAULTS.set(1);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    UUID units = Objects.requireNonNull(late.unitsOf(attempt));
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled(null, List.of(), 0));
    assertThat(late.reservationStatusOf(units)).isEqualTo("ACTIVE");
    assertThat(statusOfTheCapture(order)).isEqualTo("FAILED");
    assertThat(claimGivenBack(attempt)).as("the failed delivery gave its claim back").isTrue();

    deliverAgain(order);

    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(late.reservationOf(order)).isEqualTo(units);
    assertThat(late.reservationStatusOf(units)).isEqualTo("COMMITTED");
    assertThat(cancelling.free()).as("one unit, once").isEqualTo(free - 1);
    assertThat(late.confirmedEmailsOf(order)).isOne();
  }

  /** F2: the decision is written, and the refund fails: the next delivery asks for the same refund, and one email. */
  @Test
  void aRefundThatFailedAfterTheDecisionIsAskedOnce() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    cancelling.leaveFree(0);
    REFUND_FAULTS.set(1);

    Report report = late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("OUT_OF_STOCK", List.of(), 0));
    assertThat(statusOfTheCapture(order)).isEqualTo("FAILED");

    deliverAgain(order);

    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("OUT_OF_STOCK", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
  }

  /**
   * F3: the order moves while the payment holds its units, so the decision gives the payment back: the units go back
   * too, and the money goes back once.
   */
  @Test
  void unitsHeldForAPaymentThatGoesBackGoBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    ReservationId old = new ReservationId(late.reservationOf(order));
    inventory.release(old);
    int free = cancelling.free();
    // A cancel that comes between the new units and the decision, made straight with the order's states. Not at the
    // commit of the old units, which confirming the order tries first.
    NOT_BEFORE.set(old);
    BEFORE_COMMIT.set(
        () ->
            cancelling.states.move(
                new Move(
                    order.id(),
                    OrderStatus.PENDING_PAYMENT,
                    OrderStatus.CANCELLED,
                    Mover.shopper(order.shopper()),
                    null,
                    UUID.randomUUID())));

    Report report = late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt).decision()).isEqualTo("CANCELLED_FIRST");
    assertThat(late.reservationStatusOf(Objects.requireNonNull(late.unitsOf(attempt)))).isEqualTo("RELEASED");
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(cancelling.free()).as("nothing stays held").isEqualTo(free);
    assertThat(RazorpayStandIn.refunds(report.payment())).as("the money goes back once").hasSize(1);
  }

  /** F4: the move fails after the decision is written: nothing of the decision stays, and the next one decides. */
  @Test
  void aDecisionWhoseMoveFailsLeavesNothing() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    COMMIT_FAULTS.set(1);
    late.pays(open);
    UUID attempt = late.attemptOf(order, 1);
    UUID old = late.reservationOf(order);
    PaymentCaptured captured = late.capturedOf(order, attempt);
    PlatformTransactionManager transactions = shop.getBean(PlatformTransactionManager.class);
    OrderStates failing =
        new OrderStates(null, null, null, transactions) {
          @Override
          public Moved move(Move asked) {
            throw new DataAccessResourceFailureException("the database went away");
          }
        };

    try {
      latePaymentsWith(failing).settle(captured);
    } catch (DataAccessResourceFailureException expected) {
      // As the listener would fail.
    }

    assertThat(late.settledOf(attempt).decision()).as("rolled back").isNull();
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.reservationOf(order)).isEqualTo(old);
    assertThat(database.queryForObject(
            "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value()))
        .isEqualTo("FAILED");
    assertThat(claimGivenBack(attempt)).isTrue();

    deliverAgain(order);

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CAME_BACK");
    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(late.reservationsOf(attempt)).isOne();
  }

  /** F5: inventory is away while the payment holds stock: nothing is decided, and the next delivery decides. */
  @Test
  void inventoryAwayDecidesNothing() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    RESERVE_FAULTS.set(1);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled(null, List.of(), 0));
    assertThat(late.unitsOf(attempt)).isNull();
    assertThat(late.reservationsOf(attempt)).isZero();

    deliverAgain(order);

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CAME_BACK");
    assertThat(late.reservationsOf(attempt)).isOne();
  }

  /** F6: other units hold stock for the order at this moment: the payment waits, and is tried again. */
  @Test
  void aPaymentWaitsWhileOtherUnitsHoldStockForTheOrder(CapturedOutput output) {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    Reservation other =
        inventory.reserve(
            new ReserveStock(
                UUID.randomUUID(),
                order.id(),
                List.of(new ReserveStock.Line(new SkuId(UUID.fromString(cancelling.sku())), 1)),
                30));
    assertThat(other.outcome()).isEqualTo(ReservationOutcome.RESERVED);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt).decision()).isNull();
    assertThat(Logs.withEvent(output, "late_payment_busy"))
        .anySatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString()));

    inventory.release(Objects.requireNonNull(other.id()));
    deliverAgain(order);

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CAME_BACK");
  }

  /** F7: a delivery whose claim stays after its server stopped: the next one waits until the claim ends. */
  @Test
  void theClaimOfAStoppedDeliveryEndsByItself(CapturedOutput output) {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    UUID attempt = late.attemptOf(order, 1);
    database.update(
        "INSERT INTO orders.late_payments (payment_id, order_id, leased_until) VALUES (?, ?, now() + interval '5 minutes')",
        attempt,
        order.id().value());

    late.pays(open);

    assertThat(late.settledOf(attempt).decision()).isNull();
    assertThat(statusOfTheCapture(order)).isEqualTo("FAILED");
    assertThat(Logs.withEvent(output, "late_payment_busy"))
        .anySatisfy(line -> assertThat(line.path("why").asString()).contains("another delivery"));

    database.update("UPDATE orders.late_payments SET leased_until = now() - interval '1 second' WHERE payment_id = ?", attempt);
    deliverAgain(order);

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CAME_BACK");
  }

  /**
   * F8: the cancel's own listener could not give the order's units back yet when the late payment came: the late
   * payment gives them back first, and holds new ones, so the order holds one unit, once.
   */
  @Test
  void unitsThatTheCancelStillHoldsGoBackFirst() {
    Open open = late.open(shopper);
    Placed order = open.order();
    UUID old = late.reservationOf(order);
    int free = cancelling.free();
    RELEASE_FAULTS.set(1);
    late.ranOut(order);
    assertThat(late.reservationStatusOf(old)).as("the cancel's release failed").isEqualTo("ACTIVE");

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.reservationStatusOf(old)).isEqualTo("RELEASED");
    assertThat(late.reservationStatusOf(late.reservationOf(order))).isEqualTo("COMMITTED");
    assertThat(cancelling.free()).as("one unit, held once").isEqualTo(free);
  }

  /**
   * F9: the units that a delivery held went back before the next delivery, as the sweeper gives them back after a
   * stop of more than 75 minutes: the key finds them again, inventory refuses to commit them, and they count as no
   * stock. The order stays cancelled, and the payment goes back.
   */
  @Test
  void unitsThatWentBackAfterAStopCountAsNoStock() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    UUID cancelled = late.reservationOf(order);
    int free = cancelling.free();
    COMMIT_FAULTS.set(1);
    Report report = late.pays(open);
    UUID attempt = late.attemptOf(order, 1);
    UUID units = Objects.requireNonNull(late.unitsOf(attempt));
    inventory.release(new ReservationId(units));

    deliverAgain(order);

    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("OUT_OF_STOCK", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.reservationOf(order)).as("never the units that went back").isEqualTo(cancelled);
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
  }

  /**
   * F10: a delivery outlasted its claim, and the delivery after it settled the payment whole meanwhile: the first
   * finds the decision, follows it, and ends without a failure.
   */
  @Test
  void aDeliveryThatOutlastedItsClaimFollowsTheNext() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    UUID attempt = late.attemptOf(order, 1);
    PaymentCaptured captured =
        new PaymentCaptured(order.id(), attempt, new Money(late.totalOf(order)), Instant.now());
    LatePayments settling = shop.getBean(LatePayments.class);
    NOT_BEFORE.set(new ReservationId(late.reservationOf(order)));
    BEFORE_COMMIT.set(
        () -> {
          // The first delivery's claim runs out here, and the next one settles the payment whole.
          database.update(
              "UPDATE orders.late_payments SET leased_until = now() - interval '1 second' WHERE payment_id = ?",
              attempt);
          settling.settle(captured);
        });

    settling.settle(captured);

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CAME_BACK");
    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(late.confirmedEmailsOf(order)).isOne();
  }

  /**
   * F11: the payment confirmed its order the shop's own way while it held new units, as {@link PaidOrders} does with
   * the attempt's id as the move's key: it is no late payment, nothing is decided or refunded, and its new units go
   * back.
   */
  @Test
  void aPaymentThatConfirmedItsOrderMeanwhileIsNeverGivenBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    ReservationId old = new ReservationId(late.reservationOf(order));
    inventory.release(old);
    UUID attempt = late.attemptOf(order, 1);
    PaymentCaptured captured =
        new PaymentCaptured(order.id(), attempt, new Money(late.totalOf(order)), Instant.now());
    NOT_BEFORE.set(old);
    BEFORE_COMMIT.set(
        () -> {
          shop.getBean(OrderBook.class).markCaptured(order.id());
          cancelling.states.move(
              new Move(
                  order.id(), OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.shop(), null, attempt));
        });

    shop.getBean(LatePayments.class).settle(captured);

    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled(null, List.of(), 0));
    assertThat(late.reservationStatusOf(Objects.requireNonNull(late.unitsOf(attempt)))).isEqualTo("RELEASED");
  }

  /**
   * S1: the shopper cancelled, and the cancel's refund listener refunded the payment that came, before the late
   * payment could: the late payment finds its money going back already, and writes no email of its own.
   */
  @Test
  void aLatePaymentWhoseMoneyTheCancelRefundedAsksNothingMore(CapturedOutput output) {
    Open open = late.open(shopper);
    Placed order = open.order();
    Report report = Paying.paid(open.razorpayOrder());
    assertCancelled(cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()), order);
    cancelling.factsOf(order);
    REFUND_FAULTS.set(1);
    late.hears(order, report);
    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CANCELLED_FIRST", List.of(), 0));

    cancelListeners().refund(cancelOf(order));
    deliverAgain(order);

    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CANCELLED_FIRST", List.of(total + " PROCESSED CANCELLED"), 0));
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
    assertThat(Logs.withEvent(output, "late_payment_refunded_already"))
        .anySatisfy(line -> assertThat(line.path("paymentId").asString()).isEqualTo(attempt.toString()));
    assertThat(cancelling.factsOf(order).payment()).isEqualTo("REFUNDED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** Hands the failed delivery of the order's capture to its listener again, as the job event_retry does. */
  private void deliverAgain(Placed order) {
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(
                publication ->
                    publication.getEvent() instanceof PaymentCaptured captured
                        && captured.order().equals(order.id())));
    await().atMost(Duration.ofSeconds(20)).until(() -> !"FAILED".equals(statusOfTheCapture(order)));
    late.paying.awaitListeners();
  }

  private String statusOfTheCapture(Placed order) {
    late.paying.awaitListeners();
    return database.queryForObject(
        "SELECT status FROM platform.event_publication WHERE listener_id = 'order.confirm_paid_order'"
            + " AND serialized_event LIKE ? ORDER BY publication_date DESC LIMIT 1",
        String.class,
        "%" + order.id().value() + "%");
  }

  private boolean claimGivenBack(UUID attempt) {
    return database.queryForObject(
        "SELECT leased_until = '-infinity' FROM orders.late_payments WHERE payment_id = ?", Boolean.class, attempt);
  }

  private LatePayments latePaymentsWith(OrderStates states) {
    return new LatePayments(
        shop.getBean(OrderBook.class),
        shop.getBean(LatePaymentBook.class),
        shop.getBean(StatusHistory.class),
        states,
        inventory,
        shop.getBean(PaymentApi.class),
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class),
        shop.getBean(Clock.class),
        shop.getBean(PlatformTransactionManager.class));
  }

  private CancelledOrders cancelListeners() {
    return new CancelledOrders(
        shop.getBean(OrderBook.class),
        shop.getBean(LatePaymentBook.class),
        inventory,
        shop.getBean(PaymentApi.class),
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class));
  }

  private OrderCancelled cancelOf(Placed order) {
    UUID move = cancelling.cancelOf(order);
    Instant at =
        database
            .queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
            .toInstant();
    return new OrderCancelled(order.id(), order.number(), order.shopper(), at, "PENDING_PAYMENT", move, "SHOPPER");
  }

  /** Inventory and payment as the shop has them, which fail when a test asks. */
  static class Doubles {

    @Bean
    @Primary
    InventoryApi failingInventory(@Qualifier("inventory") InventoryApi real) {
      return new InventoryApi() {
        @Override
        public DeliveryEstimate deliveryEstimate(Pincode pincode) {
          return real.deliveryEstimate(pincode);
        }

        @Override
        public List<Available> available(List<SkuId> skus) {
          return real.available(skus);
        }

        @Override
        public Reservation reserve(ReserveStock command) {
          if (RESERVE_FAULTS.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new DataAccessResourceFailureException("inventory's database is away");
          }
          return real.reserve(command);
        }

        @Override
        public ReservationMove commit(ReservationId reservation) {
          if (!reservation.equals(NOT_BEFORE.get())) {
            Runnable before = BEFORE_COMMIT.getAndSet(null);
            if (before != null) {
              before.run();
            }
          }
          if (COMMIT_FAULTS.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new DataAccessResourceFailureException("inventory's database went away");
          }
          return real.commit(reservation);
        }

        @Override
        public ReservationMove release(ReservationId reservation) {
          if (RELEASE_FAULTS.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new DataAccessResourceFailureException("inventory's database is away");
          }
          return real.release(reservation);
        }

        @Override
        public ReservationMove consume(ReservationId reservation) {
          return real.consume(reservation);
        }

        @Override
        public ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units) {
          return real.sendBack(reservation, units);
        }

        @Override
        public ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units) {
          return real.takeBack(reservation, units);
        }
      };
    }

    @Bean
    @Primary
    PaymentApi failingPayments(@Qualifier("payments") PaymentApi real) {
      return new PaymentApi() {
        @Override
        public StartedPayment start(StartPayment command) {
          return real.start(command);
        }

        @Override
        public NextAttempt nextAttempt(OrderId order) {
          return real.nextAttempt(order);
        }

        @Override
        public VerifiedPayment verify(VerifyPayment command) {
          return real.verify(command);
        }

        @Override
        public MoneyOfOrder moneyOf(OrderId order) {
          return real.moneyOf(order);
        }

        @Override
        public List<PaymentCaptured> taken(OrderId order) {
          return real.taken(order);
        }

        @Override
        public RefundAnswer refund(RefundPayment command) {
          boolean late = command.reason() == RefundReason.PAID_LATE || command.reason() == RefundReason.PAID_TWICE;
          if (late && REFUND_FAULTS.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new DataAccessResourceFailureException("payment's database is away");
          }
          return real.refund(command);
        }
      };
    }
  }
}
