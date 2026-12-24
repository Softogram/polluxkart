package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.PaymentExpiryChecks;
import com.polluxkart.order.internal.persistence.PaymentExpiryChecks.Claimed;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.OrderId;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payments that run out (#142): takes each online order that still waits for its payment after its stock hold, asks
 * payment what became of its money, and only then confirms it, lets it wait, or cancels it. It never cancels without
 * asking, and never while Razorpay holds money of exactly the order's total. The design:
 * docs/design/low-level/issue-142-payment-expiry-job.md.
 *
 * <p>Payment asks Razorpay with no transaction open, so the job holds no row of the order meanwhile. It takes one
 * order at a time with a lease instead ({@link PaymentExpiryChecks}), and the order's own row decides at the end: a
 * cancel and a capture that meet there are one after the other, and the second changes nothing.
 */
@Component
class PaymentExpiry implements Job {

  /** How long after its placing an order paid online holds its stock, and may still be paid. */
  static final Duration HOLD = Duration.ofMinutes(Placements.HOLD_MINUTES);

  /**
   * How long a run holds an order that it takes: longer than any look can last, which is one question to Razorpay for
   * each of at most ten attempts, each of at most 25 seconds by its settings, asked again within that time.
   */
  static final Duration LEASE = Duration.ofMinutes(5);

  /** An order left waiting is looked at again by the next run: half the time between runs, so a late run is no loss. */
  static final Duration AGAIN_AFTER = Duration.ofSeconds(30);

  /**
   * An order that still waits this long after its placing is looked at less often (#143): its stock went back at
   * minute 45, and payment's job {@code payment_reconciliation} watches its money and publishes a capture as soon as
   * it hears one. This job only has to notice an end that is no capture.
   */
  static final Duration LATE = Duration.ofHours(1);

  /** How often an order that waits longer than {@link #LATE} is looked at. */
  static final Duration AGAIN_WHEN_LATE = Duration.ofMinutes(15);

  /** For the history that admins read. */
  static final String NOTE = "The time to pay ran out.";

  private static final Logger LOG = LoggerFactory.getLogger(PaymentExpiry.class);

  private final PaymentExpiryChecks checks;
  private final PaymentApi payments;
  private final PaidOrders paidOrders;
  private final OrderBook book;
  private final OrderStates states;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  PaymentExpiry(
      PaymentExpiryChecks checks,
      PaymentApi payments,
      PaidOrders paidOrders,
      OrderBook book,
      OrderStates states,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.checks = checks;
    this.payments = payments;
    this.paidOrders = paidOrders;
    this.book = book;
    this.states = states;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  @Override
  public String name() {
    return "payment_expiry";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  /** What one look did with an order. */
  enum Look {
    CANCELLED,
    CONFIRMED,
    /** Razorpay has money of exactly the amount that is not taken yet. */
    WAITING,
    /** Razorpay gave no answer. */
    UNCHECKED,
    /** Nothing: the order moved meanwhile, or its money was taken and it cannot be confirmed (#144). */
    LEFT_ALONE
  }

  /**
   * Looks at every due order once. A look that breaks off ends the run, and {@code JobRunner} writes why. The order
   * keeps its lease, so the next runs take the others first, and the one after the lease takes it again.
   *
   * @return the orders cancelled or confirmed
   */
  @Override
  public int run() {
    Instant started = clock.instant();
    Instant placedBefore = started.minus(HOLD);
    checks.addDue(placedBefore);
    Map<Look, Integer> looks = new EnumMap<>(Look.class);
    Optional<Claimed> next;
    while ((next = checks.claim(placedBefore, started, clock.instant().plus(LEASE))).isPresent()) {
      looks.merge(lookAt(next.get(), started), 1, Integer::sum);
    }
    return outcomeOf(looks);
  }

  private Look lookAt(Claimed claimed, Instant started) {
    OrderId order = claimed.order();
    MoneyOfOrder money = payments.moneyOf(order);
    return switch (money.outcome()) {
      case TAKEN -> {
        if (paidOrders.confirm(Objects.requireNonNull(money.captured()))) {
          yield Look.CONFIRMED;
        }
        // Paid, and its stock went back meanwhile, or it moved on. It is never cancelled for it.
        checks.neverAgain(order);
        yield Look.LEFT_ALONE;
      }
      case ON_ITS_WAY -> {
        checks.checkAgainAt(order, nextLook(claimed, started));
        yield Look.WAITING;
      }
      case UNKNOWN -> {
        checks.checkAgainAt(order, nextLook(claimed, started));
        yield Look.UNCHECKED;
      }
      case NONE -> cancel(order, money.attempts() > 0) ? Look.CANCELLED : Look.LEFT_ALONE;
    };
  }

  /** When an order that is left waiting is looked at again: by the next run, or in 15 minutes once it is late. */
  static Instant nextLook(Claimed claimed, Instant started) {
    boolean late = claimed.placedAt().isBefore(started.minus(LATE));
    return started.plus(late ? AGAIN_WHEN_LATE : AGAIN_AFTER);
  }

  /**
   * Cancels the order, unless it stopped waiting for its payment meanwhile: then nothing changes. Its payment becomes
   * {@code FAILED} first, which holds the order's row until the move is written, so nothing can move the order in
   * between, and the move cannot be refused.
   */
  private boolean cancel(OrderId order, boolean startedPaying) {
    return Boolean.TRUE.equals(
        transaction.execute(
            open -> {
              if (!book.markFailed(order)) {
                return false;
              }
              PayableOrder payable =
                  book.payable(order).orElseThrow(() -> new IllegalStateException("no order " + order.value()));
              states.move(
                  new Move(
                      order, OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED, Mover.shop(), NOTE, keyOf(order)));
              events.publishEvent(new PaymentRanOut(order, payable.reservation(), startedPaying));
              return true;
            }));
  }

  /** The same for every run that cancels this order, so that a repeat of the move counts once. */
  static UUID keyOf(OrderId order) {
    return UUID.nameUUIDFromBytes(("order.payment_expiry/" + order.value()).getBytes(StandardCharsets.UTF_8));
  }

  private static int outcomeOf(Map<Look, Integer> looks) {
    int cancelled = looks.getOrDefault(Look.CANCELLED, 0);
    int confirmed = looks.getOrDefault(Look.CONFIRMED, 0);
    int unchecked = looks.getOrDefault(Look.UNCHECKED, 0);
    if (!looks.isEmpty()) {
      LOG.atInfo()
          .addKeyValue("event", "payments_expired")
          .addKeyValue("cancelled", cancelled)
          .addKeyValue("confirmed", confirmed)
          .addKeyValue("waiting", looks.getOrDefault(Look.WAITING, 0))
          .addKeyValue("unchecked", unchecked)
          .addKeyValue("leftAlone", looks.getOrDefault(Look.LEFT_ALONE, 0))
          .log("looked at the online orders whose time to pay is over");
    }
    if (unchecked > 0) {
      LOG.atWarn()
          .addKeyValue("event", "payment_expiry_unchecked")
          .addKeyValue("count", unchecked)
          .log("Razorpay did not say what became of the money of some orders, which wait for the next run");
    }
    return cancelled + confirmed;
  }
}
