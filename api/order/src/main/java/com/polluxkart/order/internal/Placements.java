package com.polluxkart.order.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.internal.persistence.Attempts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.api.RedeemCoupon;
import com.polluxkart.promotion.api.Redemption;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Places an order: exactly one for each attempt of a shopper, at exactly the total that they saw, with its stock held
 * by inventory before it is saved.
 *
 * <p>Promotion, inventory and the order cannot share a transaction, so this opens none around the whole: each step
 * commits on its own, and a failure after the coupon's use or the stock is held gives them back. The row of the
 * attempt decides between two runs of one attempt, so no order is saved twice and nothing is given back that a saved
 * order holds. What a crash leaves behind, the sweepers of reservations (#124) and of coupons (#162) and the next
 * repeat of the attempt clear up. The design: docs/design/low-level/issue-133-order-placement.md and
 * docs/design/low-level/issue-162-coupons.md.
 */
@Service
public class Placements {

  /** How long an online order holds its stock before the sweeper may give it back (delegated choice, 2026-12-22). */
  static final int HOLD_MINUTES = 30;

  /** A run that has not ended after this long has died, and the next repeat of its attempt takes it over. */
  static final Duration DEAD_AFTER = Duration.ofMinutes(1);

  /** How long a repeat waits for a run of its attempt that is still at work, before it answers that it is. */
  static final Duration WAIT = Duration.ofSeconds(10);

  private static final Duration LOOK_AGAIN = Duration.ofMillis(50);

  /** New runs of attempts of one shopper; a repeat of a run is none (delegated choice, 2026-12-22). */
  static final Limit ATTEMPTS = new Limit("order_attempts_per_account", 10, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(Placements.class);

  private final Quotes quotes;
  private final InventoryApi inventory;
  private final PromotionApi promotion;
  private final CartApi cart;
  private final Attempts attempts;
  private final OrderBook book;
  private final RateLimiter limiter;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  Placements(
      Quotes quotes,
      InventoryApi inventory,
      PromotionApi promotion,
      CartApi cart,
      Attempts attempts,
      OrderBook book,
      RateLimiter limiter,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.quotes = quotes;
    this.inventory = inventory;
    this.promotion = promotion;
    this.cart = cart;
    this.attempts = attempts;
    this.book = book;
    this.limiter = limiter;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * @param key the idempotency key of the attempt, which the page makes once for an address, a way to pay and a total
   * @return the order, also for every repeat of the attempt that placed it
   * @throws ServiceException {@code order_key_reused}, {@code delivery_address_not_found}, {@code cod_not_available},
   *     {@code order_not_ready}, {@code price_changed}, {@code coupon_refused}, {@code not_enough_stock}, {@code
   *     order_being_placed}, or {@code rate_limited}. No order is made then, and neither a use of a coupon nor stock
   *     stays held for it
   */
  public PlacedOrder place(UserId shopper, UUID key, PlaceOrder asked) {
    String fingerprint = asked.fingerprint();
    // 1. A repeat of an attempt that placed its order is answered before anything else, also after a price changed.
    Optional<Attempt> known = attempts.find(shopper.value(), key);
    if (known.isPresent()) {
      sameRequest(known.get(), fingerprint);
      if (known.get().state() == Attempt.State.PLACED) {
        return placed(known.get().orderId());
      }
    }
    // 2. The run of the attempt that holds the stock and saves the order. Only a new run counts toward the limit, so
    // two requests of one attempt, which meet at its row, count once.
    Run run;
    switch (begin(shopper, key, fingerprint)) {
      case Answered answered -> {
        return answered.order();
      }
      case Run started -> run = started;
    }
    // 3. Exactly what the shopper saw, or nothing. A refusal stops the run, and nothing is held yet.
    Quote quote;
    try {
      quote =
          quotes.quote(
              shopper, asked.address(), asked.paymentMethod(), asked.coupon(), new OrderId(run.orderId()));
    } catch (RuntimeException failed) {
      return stop(shopper, key, run).orderOr(failed);
    }
    if (quote.problems().stream().anyMatch(Quote.Problem::ofCash)) {
      // Before any other problem, because paying online is the one change that the page itself offers.
      return stop(shopper, key, run)
          .orderOr(
              new ServiceException(
                  OrderErrorCode.COD_NOT_AVAILABLE, "cash on delivery is refused for " + quote.cash().refusals()));
    }
    if (!quote.canBePlaced()) {
      return stop(shopper, key, run)
          .orderOr(
              new ServiceException(OrderErrorCode.ORDER_NOT_READY, "the quote has problems " + quote.problems()));
    }
    if (!quote.total().equals(asked.expectedTotal())) {
      return stop(shopper, key, run)
          .orderOr(
              new ServiceException(
                  OrderErrorCode.PRICE_CHANGED,
                  "the shopper saw "
                      + asked.expectedTotal().paise()
                      + " paise, and the quote is "
                      + quote.total().paise()));
    }
    // 4. The coupon's use, in promotion's own transaction, before the stock, under the coupon's lock: so many shoppers
    // at once never take more uses than it allows. A coupon in a quote that can be placed applies.
    Quote.Coupon coupon = quote.coupon();
    boolean couponHeld = false;
    if (coupon != null) {
      Redemption redeemed;
      try {
        redeemed =
            promotion.redeem(
                new RedeemCoupon(
                    new OrderId(run.orderId()), shopper, coupon.code(), quote.goods(), quote.discount()));
      } catch (RuntimeException failed) {
        // Promotion may have held it before its answer was lost. A use is given back by its order, so this need not
        // wait for the sweeper: otherwise the hold would refuse the shopper's own next try for 30 minutes.
        return stopAndGiveBack(shopper, key, run, null, true).orderOr(failed);
      }
      switch (redeemed.outcome()) {
        case REDEEMED -> couponHeld = true;
        case RELEASED -> {
          // A run that died held it, and the sweeper gave it back since. The next repeat starts a new run.
          return stop(shopper, key, run)
              .orderOr(
                  new ServiceException(
                      OrderErrorCode.ORDER_BEING_PLACED, "the coupon's use of the run was released"));
        }
        case REFUSED, CHANGED -> {
          return stop(shopper, key, run)
              .orderOr(
                  new ServiceException(
                      OrderErrorCode.COUPON_REFUSED,
                      "promotion answers " + redeemed.outcome() + " " + redeemed.refusal()));
        }
      }
    }
    // 5. The stock, in inventory's own transaction.
    Reservation held;
    try {
      held =
          inventory.reserve(
              new ReserveStock(
                  run.reservationKey(),
                  new OrderId(run.orderId()),
                  quote.lines().stream()
                      .map(line -> new ReserveStock.Line(line.version().sku(), line.quantity()))
                      .toList(),
                  HOLD_MINUTES));
    } catch (RuntimeException failed) {
      // Inventory may have held it before it failed. The sweeper gives that back, and a new run holds anew.
      return stopAndGiveBack(shopper, key, run, null, couponHeld).orderOr(failed);
    }
    switch (held.outcome()) {
      case OUT_OF_STOCK -> {
        return stopAndGiveBack(shopper, key, run, null, couponHeld)
            .orderOr(
                new ServiceException(
                    OrderErrorCode.NOT_ENOUGH_STOCK, "inventory has too few of " + held.outOfStock()));
      }
      case RELEASED -> {
        // A run that died held it, and the sweeper gave it back since. The next repeat starts a new run.
        return stopAndGiveBack(shopper, key, run, null, couponHeld)
            .orderOr(
                new ServiceException(
                    OrderErrorCode.ORDER_BEING_PLACED, "the reservation of the run was released"));
      }
      case RESERVED -> {}
    }
    ReservationId reservation = held.id();
    // 6. The order, its lines, its history and its event, together with the end of the run.
    NewOrder order =
        NewOrder.of(
            new OrderId(run.orderId()),
            shopper,
            quote,
            reservation,
            Quotes.SHOP,
            // As the database keeps it, so that a repeat answers with the same moment.
            clock.instant().truncatedTo(ChronoUnit.MICROS));
    Optional<PlacedOrder> saved;
    try {
      saved = transaction.execute(status -> save(shopper, key, order));
    } catch (RuntimeException failed) {
      return stopAndGiveBack(shopper, key, run, reservation, couponHeld).orderOr(failed);
    }
    if (saved.isEmpty()) {
      // Another run of the attempt ended this one first.
      return placedOfAttempt(shopper, key)
          .orElseThrow(
              () ->
                  new ServiceException(
                      OrderErrorCode.ORDER_BEING_PLACED, "another run ended the run of " + run.orderId()));
    }
    // 7. The order stands, whatever the cart says. Its listeners make the coupon's use count for good.
    try {
      cart.takeOut(shopper, order.skus());
    } catch (RuntimeException failed) {
      LOG.atWarn()
          .setCause(failed)
          .addKeyValue("event", "ordered_lines_left_in_cart")
          .addKeyValue("orderId", run.orderId())
          .log("the ordered versions stay in the cart");
    }
    return saved.get();
  }

  private Optional<PlacedOrder> save(UserId shopper, UUID key, NewOrder order) {
    if (!attempts.end(shopper.value(), key, order.id().value(), Attempt.State.PLACED)) {
      return Optional.empty();
    }
    String number = OrderNumber.of(order.placedAt(), book.nextNumber());
    if (!book.save(order, number)) {
      // Another order of the shopper in cash was saved since the quote. The run stops, and its stock is given back.
      throw new ServiceException(
          OrderErrorCode.COD_NOT_AVAILABLE, "the shopper has the most of open cash orders since the quote");
    }
    events.publishEvent(new OrderPlaced(order.id(), number, shopper, order.placedAt()));
    return Optional.of(
        new PlacedOrder(
            order.id(), number, order.status(), order.paymentMethod(), order.total(), order.placedAt()));
  }

  /** The start of a run, or the order of a run that placed it meanwhile. */
  private sealed interface Start permits Run, Answered {}

  /**
   * @param orderId the order that this run saves, and that its reservation names
   * @param reservationKey the key of its reservation, the same for a run taken over
   */
  private record Run(UUID orderId, UUID reservationKey) implements Start {}

  private record Answered(PlacedOrder order) implements Start {}

  /**
   * Claims the attempt, or starts it again, or takes over a run that died. A run that is at work is waited for, up to
   * {@link #WAIT}.
   *
   * @throws ServiceException {@code rate_limited} for a new run over the limit, which then writes nothing
   */
  private Start begin(UserId shopper, UUID key, String fingerprint) {
    long until = System.nanoTime() + WAIT.toNanos();
    while (true) {
      Optional<Start> start = transaction.execute(status -> tryToBegin(shopper, key, fingerprint));
      if (start.isPresent()) {
        return start.get();
      }
      if (System.nanoTime() - until > 0) {
        throw new ServiceException(
            OrderErrorCode.ORDER_BEING_PLACED, "another request of the attempt is at work for " + WAIT);
      }
      try {
        Thread.sleep(LOOK_AGAIN);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new ServiceException(OrderErrorCode.ORDER_BEING_PLACED, "stopped while waiting", e);
      }
    }
  }

  /** In one transaction, under the lock of the attempt's row. Nothing when a run is at work. */
  private Optional<Start> tryToBegin(UserId shopper, UUID key, String fingerprint) {
    Instant now = clock.instant();
    Optional<Attempt> claimed = attempts.claim(shopper.value(), key, fingerprint, now);
    if (claimed.isPresent()) {
      counted(shopper);
      return Optional.of(runOf(claimed.get()));
    }
    Attempt attempt =
        attempts
            .hold(shopper.value(), key)
            .orElseThrow(() -> new IllegalStateException("an attempt is never deleted"));
    sameRequest(attempt, fingerprint);
    return switch (attempt.state()) {
      case PLACED -> Optional.of(new Answered(placed(attempt.orderId())));
      case STOPPED -> {
        counted(shopper);
        yield Optional.of(runOf(attempts.startAgain(shopper.value(), key, now)));
      }
      case PLACING -> {
        if (attempt.startedAt().plus(DEAD_AFTER).isAfter(now)) {
          yield Optional.empty();
        }
        attempts.takeOver(shopper.value(), key, now);
        yield Optional.of(runOf(attempt));
      }
    };
  }

  /**
   * A new run counts toward the limit. It is counted in the transaction that starts it, so that a refusal rolls the
   * start back and leaves nothing.
   */
  private void counted(UserId shopper) {
    limiter.count(ATTEMPTS, shopper.value().toString());
  }

  private static Run runOf(Attempt attempt) {
    return new Run(attempt.orderId(), attempt.reservationKey());
  }

  /**
   * How a stop ended.
   *
   * @param byThis this call stopped the run, so its stock, if any, belongs to no order
   * @param placed the order that a run of the attempt saved, which the stock belongs to. Null when there is none
   */
  private record Ended(boolean byThis, @Nullable PlacedOrder placed) {

    /** The order of the attempt, when a run saved one, or else the failure of this run. */
    PlacedOrder orderOr(RuntimeException failure) {
      if (placed == null) {
        throw failure;
      }
      return placed;
    }
  }

  /**
   * Ends the run as stopped, when it is still the attempt's run. A stop that fails is written into the log: the run
   * then counts as dead after {@link #DEAD_AFTER}, and the next repeat takes it over.
   */
  private Ended stop(UserId shopper, UUID key, Run run) {
    try {
      boolean byThis =
          Boolean.TRUE.equals(
              transaction.execute(
                  status -> attempts.end(shopper.value(), key, run.orderId(), Attempt.State.STOPPED)));
      return new Ended(byThis, byThis ? null : placedOfAttempt(shopper, key).orElse(null));
    } catch (RuntimeException failed) {
      LOG.atWarn()
          .setCause(failed)
          .addKeyValue("event", "order_attempt_not_stopped")
          .addKeyValue("orderId", run.orderId())
          .log("the attempt of an order could not be stopped");
      return new Ended(false, null);
    }
  }

  /**
   * Stops the run, and gives back what it holds when this stop won: then no run can save its order any more. Only the
   * stop that won gives anything back: otherwise it belongs to an order that another run of the attempt saved.
   *
   * @param reservation the run's stock, or null when it is not known whether inventory holds any, which its sweeper
   *     then gives back
   * @param couponHeld the run holds a use of a coupon, or may hold one: promotion gives back a use by its order, and
   *     answers NONE when it holds none
   */
  private Ended stopAndGiveBack(
      UserId shopper, UUID key, Run run, @Nullable ReservationId reservation, boolean couponHeld) {
    Ended ended = stop(shopper, key, run);
    if (ended.byThis()) {
      if (reservation != null) {
        giveBack(reservation, run);
      }
      if (couponHeld) {
        giveBackCoupon(run);
      }
    }
    return ended;
  }

  /** The coupon's use of a run whose order was never saved. Should that fail too, the sweeper gives it back (#162). */
  private void giveBackCoupon(Run run) {
    try {
      promotion.release(new OrderId(run.orderId()));
    } catch (RuntimeException failed) {
      LOG.atWarn()
          .setCause(failed)
          .addKeyValue("event", "order_coupon_not_released")
          .addKeyValue("orderId", run.orderId())
          .log("the coupon's use of an order that was not saved waits for the sweeper");
    }
  }

  /** The stock of a run whose order was never saved. Should that fail too, the sweeper gives it back (#124). */
  private void giveBack(ReservationId reservation, Run run) {
    try {
      inventory.release(reservation);
    } catch (RuntimeException failed) {
      LOG.atWarn()
          .setCause(failed)
          .addKeyValue("event", "order_stock_not_released")
          .addKeyValue("orderId", run.orderId())
          .addKeyValue("reservationId", reservation.value())
          .log("the stock of an order that was not saved waits for the sweeper");
    }
  }

  private Optional<PlacedOrder> placedOfAttempt(UserId shopper, UUID key) {
    return attempts
        .find(shopper.value(), key)
        .filter(attempt -> attempt.state() == Attempt.State.PLACED)
        .map(attempt -> placed(attempt.orderId()));
  }

  private PlacedOrder placed(UUID order) {
    return book.placed(order)
        .orElseThrow(() -> new IllegalStateException("a placed attempt has its order " + order));
  }

  private static void sameRequest(Attempt attempt, String fingerprint) {
    if (!attempt.fingerprint().equals(fingerprint)) {
      throw new ServiceException(
          OrderErrorCode.ORDER_KEY_REUSED, "the key came before with another address, way to pay or total");
    }
  }
}
