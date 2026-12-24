package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.PaymentMismatch;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyOutcome;
import com.polluxkart.payment.internal.PaymentGateway.ProviderPayment;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one place where money counts as taken (#139). Whoever hears from Razorpay about a payment brings it here: the
 * check of what the window reported, and later Razorpay's own messages (#140). The first one writes it and publishes
 * {@link PaymentCaptured}, and every other one changes nothing.
 */
@Component
class Captures {

  private static final Logger LOG = LoggerFactory.getLogger(Captures.class);

  private final PaymentAttempts attempts;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Captures(
      PaymentAttempts attempts,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.attempts = attempts;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * Compares what Razorpay says about a payment with what this attempt asked for, and writes what follows: captured, a
   * mismatch, or nothing while the money is not taken yet.
   *
   * @param said by Razorpay itself, never by a browser
   * @return where the attempt stands now, whoever brought it there
   */
  VerifiedPayment settle(Attempt attempt, ProviderPayment said) {
    // As the database keeps it, so that the event and every later answer name the same moment.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    PaymentMismatch.Kind wrong = wrongIn(attempt, said);
    if (wrong != null) {
      mismatched(attempt, said, new PaymentMismatch(wrong, said.paise(), said.currency(), now));
    } else if (said.state() == ProviderPayment.State.CAPTURED) {
      captured(attempt, said, now);
    }
    return answerOf(attempts.byId(attempt.id()));
  }

  /** The answer for an attempt as it is kept. */
  static VerifiedPayment answerOf(Attempt attempt) {
    return switch (attempt.status()) {
      case CAPTURED ->
          new VerifiedPayment(
              VerifyOutcome.CAPTURED, captureOf(attempt, Objects.requireNonNull(attempt.capturedAt())));
      case MISMATCHED -> new VerifiedPayment(VerifyOutcome.MISMATCHED, null);
      case CREATING, CREATED, NOT_CREATED, AUTHORIZED -> new VerifiedPayment(VerifyOutcome.NOT_CAPTURED_YET, null);
    };
  }

  private static PaymentCaptured captureOf(Attempt attempt, Instant at) {
    return new PaymentCaptured(new OrderId(attempt.orderId()), attempt.id(), attempt.amount(), at);
  }

  /**
   * Whether a payment is for exactly what this attempt asked: its Razorpay order, its currency and its amount, and
   * not refunded. Only such a payment can pay the order, also before its money is taken (#142).
   */
  static boolean asAsked(Attempt attempt, ProviderPayment said) {
    return wrongIn(attempt, said) == null;
  }

  /** The first thing that is not as the attempt asked, also when the money is not taken yet. Null when all is. */
  private static PaymentMismatch.@Nullable Kind wrongIn(Attempt attempt, ProviderPayment said) {
    if (!said.razorpayOrderId().equals(attempt.razorpayOrderId())) {
      return PaymentMismatch.Kind.ORDER;
    }
    if (!said.currency().equals(attempt.currency())) {
      return PaymentMismatch.Kind.CURRENCY;
    }
    if (said.paise() != attempt.amount().paise()) {
      return PaymentMismatch.Kind.AMOUNT;
    }
    return said.state() == ProviderPayment.State.REFUNDED ? PaymentMismatch.Kind.REFUNDED : null;
  }

  private void captured(Attempt attempt, ProviderPayment said, Instant now) {
    boolean first =
        Boolean.TRUE.equals(
            transaction.execute(
                status -> {
                  if (!attempts.captured(attempt.id(), said.id(), now)) {
                    return false;
                  }
                  events.publishEvent(captureOf(attempt, now));
                  return true;
                }));
    if (!first && !said.id().equals(attempts.byId(attempt.id()).razorpayPaymentId())) {
      // Two payments of one Razorpay order, which Razorpay says it never takes. The refund is #144's.
      LOG.atError()
          .addKeyValue("event", "payment_captured_twice")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("razorpayPaymentId", said.id())
          .log("Razorpay took money a second time for an attempt that was paid");
    }
  }

  private void mismatched(Attempt attempt, ProviderPayment said, PaymentMismatch mismatch) {
    boolean first =
        Boolean.TRUE.equals(
            transaction.execute(status -> attempts.mismatched(attempt.id(), said.id(), mismatch)));
    if (first) {
      LOG.atError()
          .addKeyValue("event", "payment_mismatch")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("mismatch", mismatch.kind().name())
          .addKeyValue("razorpayPaymentId", said.id())
          .addKeyValue("askedPaise", attempt.amount().paise())
          .addKeyValue("razorpayPaise", mismatch.paise())
          .addKeyValue("razorpayCurrency", mismatch.currency())
          .log("a payment is not what the shop asked for, and its order is not confirmed");
    }
  }
}
