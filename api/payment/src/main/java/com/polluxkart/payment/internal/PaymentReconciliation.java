package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.internal.persistence.AttemptChecks;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import com.polluxkart.shared.Job;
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
import org.springframework.stereotype.Component;

/**
 * Payments that hang (#143): watches every attempt that Razorpay could still pay, from an hour after it began until
 * Razorpay can no longer capture its money by itself, also when its order no longer waits. It writes what Razorpay
 * says through {@link RazorpayMoney}, so a capture that nobody reported publishes {@code PaymentCaptured} like any
 * other, and order's listener confirms. It counts the attempts whose money Razorpay holds and has not taken, for the
 * alarm. It never captures and never refunds. The design: docs/design/low-level/issue-143-payment-reconciliation.md.
 *
 * <p>Razorpay is asked with no transaction open, so the job holds no row of the attempt meanwhile. It takes one at a
 * time with a lease instead ({@link AttemptChecks}), and the writes of a capture change nothing when another path wrote
 * it first.
 */
@Component
class PaymentReconciliation implements Job {

  /**
   * How long a run holds an attempt that it takes: longer than one look can last, which is one question to Razorpay
   * of at most 25 seconds by its settings, asked again within that time.
   */
  static final Duration LEASE = Duration.ofMinutes(5);

  private static final Logger LOG = LoggerFactory.getLogger(PaymentReconciliation.class);

  private final AttemptChecks checks;
  private final PaymentAttempts attempts;
  private final RazorpayMoney money;
  private final Clock clock;

  PaymentReconciliation(AttemptChecks checks, PaymentAttempts attempts, RazorpayMoney money, Clock clock) {
    this.checks = checks;
    this.attempts = attempts;
    this.money = money;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "payment_reconciliation";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(5);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  /** What one look did with an attempt. */
  enum Look {
    /** Razorpay took the money, and this look was the first to hear it. */
    CAPTURED,
    STUCK,
    QUIET,
    /** Its watch ended: captured before, or Razorpay can no longer be paid for it. */
    DONE,
    GIVEN_UP
  }

  /**
   * Looks at every attempt that is due, once. A look that breaks off ends the run, and {@code JobRunner} writes why.
   * The attempt keeps its lease, so the next runs take the others first, and the one after the lease takes it again.
   *
   * @return the attempts whose watch ended in this run
   */
  @Override
  public int run() {
    Instant started = clock.instant();
    checks.addDue(started.minus(AttemptWatch.WATCH_FROM));
    Map<Look, Integer> looks = new EnumMap<>(Look.class);
    Optional<UUID> next;
    while ((next = checks.claim(started, clock.instant().plus(LEASE))).isPresent()) {
      looks.merge(lookAt(next.get(), started), 1, Integer::sum);
    }
    return outcomeOf(looks, checks.stuckCount());
  }

  private Look lookAt(UUID id, Instant started) {
    Attempt attempt = attempts.byId(id);
    if (attempt.status() == AttemptStatus.CAPTURED) {
      // Taken meanwhile, by the page, a message or order's job.
      checks.done(id);
      return Look.DONE;
    }
    RazorpayMoney.Heard heard = money.ask(attempt);
    AttemptWatch.Next next =
        AttemptWatch.after(heard.outcome(), started, attempt.startedAt(), heard.newestPayment());
    if (next.at() != null && !next.at().isAfter(started)) {
      // The claim would take the attempt again in this run, and Razorpay would be asked about it in a loop that
      // nothing stops. Ending the run leaves the attempt its lease, and job_failed says why every 5 minutes.
      throw new IllegalStateException(
          "the next look at attempt " + id + " must come after the run that began at " + started);
    }
    return switch (next.step()) {
      case STUCK -> {
        checks.stuck(id, started, Objects.requireNonNull(next.at()));
        yield Look.STUCK;
      }
      case QUIET -> {
        checks.quiet(id, Objects.requireNonNull(next.at()));
        yield Look.QUIET;
      }
      case DONE -> {
        checks.done(id);
        yield heard.outcome() == MoneyOutcome.TAKEN ? Look.CAPTURED : Look.DONE;
      }
      case GIVEN_UP -> {
        if (!checks.giveUp(id, started)) {
          // Captured meanwhile: a capture always wins.
          checks.done(id);
          yield Look.DONE;
        }
        LOG.atError()
            .addKeyValue("event", "payment_given_up")
            .addKeyValue("orderId", attempt.orderId())
            .addKeyValue("attempt", attempt.attempt())
            .addKeyValue("razorpayOrderId", attempt.razorpayOrderId())
            .log(
                "Razorpay still calls money of an attempt authorized or at work after it could no longer take it:"
                    + " its order no longer waits for it, and a person checks that Razorpay gives it back");
        yield Look.GIVEN_UP;
      }
    };
  }

  private static int outcomeOf(Map<Look, Integer> looks, int stuck) {
    int captured = looks.getOrDefault(Look.CAPTURED, 0);
    int done = looks.getOrDefault(Look.DONE, 0);
    int givenUp = looks.getOrDefault(Look.GIVEN_UP, 0);
    if (!looks.isEmpty()) {
      LOG.atInfo()
          .addKeyValue("event", "payments_reconciled")
          .addKeyValue("looked", looks.values().stream().mapToInt(Integer::intValue).sum())
          .addKeyValue("captured", captured)
          .addKeyValue("stuck", looks.getOrDefault(Look.STUCK, 0))
          .addKeyValue("quiet", looks.getOrDefault(Look.QUIET, 0))
          .addKeyValue("done", done)
          .addKeyValue("givenUp", givenUp)
          .log("asked Razorpay about the attempts that it could still pay");
    }
    if (stuck > 0) {
      LOG.atWarn()
          .addKeyValue("event", "payments_stuck")
          .addKeyValue("count", stuck)
          .log("Razorpay holds money of some attempts that it has not taken, or does not answer about them");
    }
    return captured + done + givenUp;
  }
}
