package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyOutcome;
import com.polluxkart.payment.internal.PaymentGateway.ProviderPayment;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What Razorpay holds of the money of one attempt, asked with no transaction open, and written down as it is heard.
 * Order's job hears it through {@code PaymentApi.moneyOf} (#142), and the job {@code payment_reconciliation} through
 * its own looks (#143). Both ask the same question and write the same way, so whichever hears a capture first writes
 * it, and the other changes nothing.
 */
@Component
class RazorpayMoney {

  private static final Logger LOG = LoggerFactory.getLogger(RazorpayMoney.class);

  private final PaymentAttempts attempts;
  private final PaymentGateway gateway;
  private final Captures captures;
  private final TransactionTemplate transaction;

  RazorpayMoney(
      PaymentAttempts attempts, PaymentGateway gateway, Captures captures, PlatformTransactionManager transactions) {
    this.attempts = attempts;
    this.gateway = gateway;
    this.captures = captures;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * What one question heard.
   *
   * @param outcome as for a whole order: {@code TAKEN} for a capture of exactly the amount, {@code ON_ITS_WAY} for
   *     money of exactly the amount that is authorized or at work, {@code UNKNOWN} when Razorpay did not answer, and
   *     {@code NONE} for anything else
   * @param captured what was taken, exactly when {@code TAKEN}
   * @param newestPayment when Razorpay created the newest payment that it named, or nothing when it named none or did
   *     not answer
   */
  record Heard(MoneyOutcome outcome, @Nullable PaymentCaptured captured, @Nullable Instant newestPayment) {

    Heard {
      Objects.requireNonNull(outcome, "outcome");
      if ((outcome == MoneyOutcome.TAKEN) != (captured != null)) {
        throw new IllegalArgumentException("money that was taken says what was taken, and nothing else does");
      }
    }
  }

  /**
   * Asks Razorpay for every payment of the attempt's Razorpay order, and writes what it says, in the order in which
   * Razorpay names them: a capture or a refund through {@link Captures#settle}, money authorized for exactly the
   * amount as {@code AUTHORIZED}, and nothing for a payment at work or failed. The first capture of exactly the amount
   * ends the question.
   *
   * @param attempt one that has a Razorpay order
   */
  Heard ask(Attempt attempt) {
    String razorpayOrder =
        Objects.requireNonNull(attempt.razorpayOrderId(), "only an attempt with a Razorpay order can have been paid");
    List<ProviderPayment> said;
    try {
      said = gateway.paymentsOf(razorpayOrder);
    } catch (GatewayFailure failed) {
      LOG.atWarn()
          .addKeyValue("event", "payment_not_checked")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("failure", failed.kind().name())
          .log("Razorpay did not say which payments an attempt has");
      return new Heard(MoneyOutcome.UNKNOWN, null, null);
    }
    boolean onItsWay = false;
    Instant newest = null;
    for (ProviderPayment payment : said) {
      if (newest == null || payment.createdAt().isAfter(newest)) {
        newest = payment.createdAt();
      }
      switch (payment.state()) {
        case CAPTURED, REFUNDED -> {
          VerifiedPayment settled = captures.settle(attempt, payment);
          if (settled.outcome() == VerifyOutcome.CAPTURED) {
            return new Heard(MoneyOutcome.TAKEN, settled.captured(), newest);
          }
        }
        case AUTHORIZED -> {
          if (Captures.asAsked(attempt, payment)) {
            transaction.execute(status -> attempts.authorized(attempt.id(), payment.id()));
            onItsWay = true;
          } else {
            captures.settle(attempt, payment);
          }
        }
        case PENDING -> onItsWay |= Captures.asAsked(attempt, payment);
        case FAILED -> {
          // It may still be authorized late, and then Razorpay says so the next time it is asked.
        }
      }
    }
    return new Heard(onItsWay ? MoneyOutcome.ON_ITS_WAY : MoneyOutcome.NONE, null, newest);
  }
}
