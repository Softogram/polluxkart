package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.api.StartOutcome;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyOutcome;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.payment.internal.PaymentGateway.ProviderOrder;
import com.polluxkart.payment.internal.PaymentGateway.ProviderPayment;
import com.polluxkart.payment.internal.persistence.AttemptChecks;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import com.polluxkart.payment.internal.persistence.PaymentEvents;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts attempts to pay orders, and checks what Razorpay's window reports about them. Each request opens no
 * transaction of its own around the whole: a short one writes what is about to happen, Razorpay is asked with none
 * open, and a second short one writes what Razorpay said. A slow Razorpay then holds no database connection and no
 * lock.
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
  private final PaymentEvents events;
  private final AttemptChecks checks;
  private final PaymentGateway gateway;
  private final Captures captures;
  private final RazorpayMoney money;
  private final Refunds refunds;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Payments(
      PaymentAttempts attempts,
      PaymentEvents events,
      AttemptChecks checks,
      PaymentGateway gateway,
      Captures captures,
      RazorpayMoney money,
      Refunds refunds,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.attempts = attempts;
    this.events = events;
    this.checks = checks;
    this.gateway = gateway;
    this.captures = captures;
    this.money = money;
    this.refunds = refunds;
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
    NextAttempt next = AttemptRule.next(payable.attempts(), statusesOf(command.order()));
    if (next == NextAttempt.BEING_CHECKED) {
      return new Claim(beingChecked(payable.amount()), null, 0);
    }
    var earlier = attempts.byKey(command.order().value(), command.idempotencyKey());
    if (earlier.isPresent()) {
      return new Claim(answerFor(earlier.get(), now), null, 0);
    }
    if (next == NextAttempt.ATTEMPTS_USED_UP) {
      return new Claim(
          new StartedPayment(StartOutcome.ATTEMPTS_USED_UP, 0, null, null, payable.amount(), "INR"), null, 0);
    }
    UUID id = attempts.begin(payable, command.idempotencyKey(), now);
    return new Claim(null, id, payable.attempts() + 1);
  }

  @Override
  public NextAttempt nextAttempt(OrderId order) {
    List<AttemptStatus> statuses = statusesOf(order);
    return AttemptRule.next(statuses.size(), statuses);
  }

  /** Where each attempt of the order stands, with one query. */
  private List<AttemptStatus> statusesOf(OrderId order) {
    return attempts.of(List.of(order.value())).stream().map(Attempt::status).toList();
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
      case AUTHORIZED, CAPTURED, MISMATCHED -> beingChecked(attempt.amount());
    };
  }

  private static StartedPayment beingChecked(Money amount) {
    return new StartedPayment(StartOutcome.BEING_CHECKED, 0, null, null, amount, "INR");
  }

  private StartedPayment created(int attempt, String razorpayOrderId, Money amount) {
    return new StartedPayment(StartOutcome.CREATED, attempt, razorpayOrderId, gateway.keyId(), amount, "INR");
  }

  private static StartedPayment notCreated(int attempt, Money amount) {
    return new StartedPayment(StartOutcome.NOT_CREATED, attempt, null, null, amount, "INR");
  }

  @Override
  public VerifiedPayment verify(VerifyPayment command) {
    Attempt attempt = signedFor(command);
    if (attempt == null) {
      LOG.atWarn()
          .addKeyValue("event", "payment_signature_refused")
          .addKeyValue("orderId", command.order().value())
          .log("the report of a payment is not signed for this order, and changes nothing");
      return new VerifiedPayment(VerifyOutcome.NOT_GENUINE, null);
    }
    if (attempt.status() == AttemptStatus.CAPTURED
        && command.razorpayPaymentId().equals(attempt.razorpayPaymentId())) {
      return Captures.answerOf(attempt);
    }
    // Kept before Razorpay is asked, so that the shop remembers the payment also when no answer comes.
    transaction.execute(status -> attempts.authorized(attempt.id(), command.razorpayPaymentId()));
    ProviderPayment said;
    try {
      said = gateway.fetchPayment(command.razorpayPaymentId());
    } catch (GatewayFailure failed) {
      LOG.atWarn()
          .addKeyValue("event", "payment_not_checked")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("failure", failed.kind().name())
          .log("Razorpay did not say what became of a payment");
      return new VerifiedPayment(VerifyOutcome.UNAVAILABLE, null);
    }
    return captures.settle(attempt, said);
  }

  @Override
  public MoneyOfOrder moneyOf(OrderId order) {
    List<Attempt> all = attempts.of(List.of(order.value()));
    MoneyOfOrder taken = takenIn(all);
    if (taken != null) {
      return taken;
    }
    // Only an attempt whose Razorpay order a browser was given can have been paid.
    List<Attempt> payable = all.stream().filter(attempt -> attempt.razorpayOrderId() != null).toList();
    Set<UUID> givenUp = checks.givenUp(payable.stream().map(Attempt::id).toList());
    boolean unknown = false;
    boolean onItsWay = false;
    for (Attempt attempt : payable) {
      RazorpayMoney.Heard heard = money.ask(attempt);
      switch (heard.outcome()) {
        case TAKEN -> {
          return new MoneyOfOrder(MoneyOutcome.TAKEN, heard.captured(), all.size());
        }
        case UNKNOWN -> unknown = true;
        // Razorpay can no longer take the money of an attempt that payment_reconciliation gave up (#143).
        case ON_ITS_WAY -> onItsWay |= !givenUp.contains(attempt.id());
        case NONE -> {
          // Nothing of this attempt can pay the order.
        }
      }
    }
    MoneyOutcome outcome = unknown ? MoneyOutcome.UNKNOWN : onItsWay ? MoneyOutcome.ON_ITS_WAY : MoneyOutcome.NONE;
    return new MoneyOfOrder(outcome, null, all.size());
  }

  @Override
  public List<PaymentCaptured> taken(OrderId order) {
    return refunds.taken(order);
  }

  @Override
  public RefundAnswer refund(RefundPayment command) {
    return refunds.refund(command);
  }

  /**
   * What was taken, when one of these attempts is captured. A refund of it changes nothing here: the attempt stays
   * {@code CAPTURED}, so the order stays paid, and Razorpay, which calls such a payment refunded, is not asked (#145).
   */
  private static @Nullable MoneyOfOrder takenIn(List<Attempt> all) {
    return all.stream()
        .filter(attempt -> attempt.status() == AttemptStatus.CAPTURED)
        .findFirst()
        .map(attempt -> new MoneyOfOrder(MoneyOutcome.TAKEN, Captures.answerOf(attempt).captured(), all.size()))
        .orElse(null);
  }

  /** The attempt of this order whose Razorpay order the report is signed for. Null when it is none of them. */
  private @Nullable Attempt signedFor(VerifyPayment command) {
    return attempts.of(List.of(command.order().value())).stream()
        .filter(
            attempt ->
                attempt.razorpayOrderId() != null
                    && gateway.genuine(
                        attempt.razorpayOrderId(), command.razorpayPaymentId(), command.razorpaySignature()))
        .findFirst()
        .orElse(null);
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
                    attempt.startedAt(),
                    attempt.razorpayPaymentId(),
                    attempt.capturedAt(),
                    attempt.mismatch()))
        .toList();
  }

  @Override
  public List<SavedPaymentMessage> messagesOf(List<OrderId> orders) {
    return events.ofOrders(orders.stream().map(OrderId::value).toList()).stream()
        .map(
            kept ->
                new SavedPaymentMessage(
                    new OrderId(kept.orderId()),
                    kept.attempt(),
                    kept.event(),
                    kept.receivedAt(),
                    // Razorpay sends JSON, which is UTF-8, and only a readable message names an order.
                    new String(kept.body(), StandardCharsets.UTF_8)))
        .toList();
  }

  @Override
  public List<SavedRefund> refundsOf(List<OrderId> orders) {
    return refunds.refundsOf(orders);
  }
}
