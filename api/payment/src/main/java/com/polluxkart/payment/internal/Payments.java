package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.StartOutcome;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.internal.PaymentGateway.ProviderOrder;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts attempts to pay orders. Each request opens no transaction of its own around the whole: a short one claims the
 * attempt, Razorpay is asked with none open, and a second short one writes what Razorpay said. A slow Razorpay then
 * holds no database connection and no lock.
 */
@Service
class Payments implements PaymentApi, PaymentDataApi {

  /**
   * How long an attempt may stay {@code CREATING} before a repeat of its key closes it. A request that asks Razorpay
   * ends within the times to connect and to answer, at most 25 seconds by its settings, so one still {@code CREATING}
   * after this died on the way.
   */
  static final Duration STILL_AT_WORK = Duration.ofSeconds(30);

  private static final Logger LOG = LoggerFactory.getLogger(Payments.class);

  private final PaymentAttempts attempts;
  private final PaymentGateway gateway;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Payments(
      PaymentAttempts attempts,
      PaymentGateway gateway,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.attempts = attempts;
    this.gateway = gateway;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /** What the first transaction decided: an answer straight away, or a new attempt to ask Razorpay for. */
  private record Claim(@Nullable StartedPayment answer, @Nullable UUID newAttempt, int number) {}

  @Override
  public StartedPayment start(StartPayment command) {
    Claim claim = transaction.execute(status -> claim(command));
    if (claim.answer() != null) {
      return claim.answer();
    }
    UUID id = claim.newAttempt();
    ProviderOrder made;
    try {
      made = gateway.createOrder(command.amount(), id, command.orderNumber());
    } catch (GatewayFailure failed) {
      transaction.execute(status -> attempts.notCreated(id, failed.kind().name(), clock.instant()));
      LOG.atWarn()
          .addKeyValue("event", "payment_not_created")
          .addKeyValue("orderId", command.order().value())
          .addKeyValue("attempt", claim.number())
          .addKeyValue("failure", failed.kind().name())
          .log("Razorpay did not create the order of a payment, and the attempt is closed");
      return notCreated(claim.number(), command.amount());
    }
    if (Boolean.TRUE.equals(transaction.execute(status -> attempts.created(id, made.id(), clock.instant())))) {
      return created(claim.number(), made.id(), made.amount());
    }
    // A repeat of the key closed it while Razorpay was asked. The row has the last word.
    return answerFor(attempts.byId(id), clock.instant());
  }

  /** In the first transaction, under the hold of the order's row. */
  private Claim claim(StartPayment command) {
    Instant now = clock.instant();
    var payable = attempts.hold(command.order().value(), command.amount(), now);
    if (!payable.amount().equals(command.amount())) {
      throw new IllegalStateException(
          "order " + command.order().value() + " was asked to pay another amount than before: its total never changes");
    }
    var earlier = attempts.byKey(command.order().value(), command.idempotencyKey());
    if (earlier.isPresent()) {
      return new Claim(answerFor(earlier.get(), now), null, 0);
    }
    if (payable.attempts() >= MOST_ATTEMPTS) {
      return new Claim(
          new StartedPayment(StartOutcome.ATTEMPTS_USED_UP, 0, null, null, payable.amount(), "INR"), null, 0);
    }
    UUID id = attempts.begin(payable, command.idempotencyKey(), now);
    return new Claim(null, id, payable.attempts() + 1);
  }

  /** The answer for an attempt that a key started before. Closes one that died on its way. */
  private StartedPayment answerFor(Attempt attempt, Instant now) {
    return switch (attempt.status()) {
      case CREATED -> created(attempt.attempt(), attempt.razorpayOrderId(), attempt.amount());
      case NOT_CREATED -> notCreated(attempt.attempt(), attempt.amount());
      case CREATING -> {
        if (attempt.startedAt().plus(STILL_AT_WORK).isAfter(now)) {
          yield new StartedPayment(
              StartOutcome.BEING_CREATED, attempt.attempt(), null, null, attempt.amount(), "INR");
        }
        if (attempts.notCreated(attempt.id(), "ABANDONED", now)) {
          LOG.atWarn()
              .addKeyValue("event", "payment_abandoned")
              .addKeyValue("orderId", attempt.orderId())
              .addKeyValue("attempt", attempt.attempt())
              .log("an attempt that never heard from Razorpay is closed");
          yield notCreated(attempt.attempt(), attempt.amount());
        }
        // Its own request ended it meanwhile.
        yield answerFor(attempts.byId(attempt.id()), now);
      }
    };
  }

  private StartedPayment created(int attempt, String razorpayOrderId, Money amount) {
    return new StartedPayment(StartOutcome.CREATED, attempt, razorpayOrderId, gateway.keyId(), amount, "INR");
  }

  private static StartedPayment notCreated(int attempt, Money amount) {
    return new StartedPayment(StartOutcome.NOT_CREATED, attempt, null, null, amount, "INR");
  }

  @Override
  public List<SavedPayment> paymentsOf(List<OrderId> orders) {
    return attempts.of(orders.stream().map(OrderId::value).toList()).stream()
        .map(
            attempt ->
                new SavedPayment(
                    new OrderId(attempt.orderId()),
                    attempt.attempt(),
                    attempt.amount(),
                    attempt.currency(),
                    attempt.status(),
                    attempt.razorpayOrderId(),
                    attempt.startedAt()))
        .toList();
  }
}
