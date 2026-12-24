package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.internal.PaymentGateway.ProviderEvent;
import com.polluxkart.payment.internal.PaymentGateway.ProviderPayment;
import com.polluxkart.payment.internal.PaymentGateway.ProviderRefund;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.PaymentAttempts.Attempt;
import com.polluxkart.payment.internal.persistence.PaymentEvents;
import com.polluxkart.payment.internal.persistence.PaymentEvents.KeptEvent;
import com.polluxkart.payment.internal.persistence.PaymentEvents.NewEvent;
import com.polluxkart.payment.internal.persistence.PaymentEvents.Outcome;
import com.polluxkart.payment.internal.persistence.RefundBook;
import com.polluxkart.payment.internal.persistence.RefundBook.Refund;
import com.polluxkart.shared.ServiceException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Razorpay's messages to the shop (#140). A message is checked and kept while Razorpay waits, which takes
 * milliseconds, and the listener asks Razorpay about its payment after the answer. What Razorpay says then goes to
 * {@link Captures#settle}, as the page's report does, so the order ends the same whichever comes first. A message
 * that a refund was processed or failed is settled in the same way (#145): Razorpay is asked about the refund, and
 * what it says goes to {@link RazorpayRefunds#write}, as the job's look does.
 */
@Service
public class RazorpayMessages {

  private static final Logger LOG = LoggerFactory.getLogger(RazorpayMessages.class);

  private static final String FAILED = "payment.failed";

  private final PaymentEvents events;
  private final PaymentAttempts attempts;
  private final PaymentGateway gateway;
  private final Captures captures;
  private final RefundBook refunds;
  private final RazorpayRefunds razorpayRefunds;
  private final ApplicationEventPublisher publisher;
  private final TransactionTemplate transaction;
  private final Clock clock;

  RazorpayMessages(
      PaymentEvents events,
      PaymentAttempts attempts,
      PaymentGateway gateway,
      Captures captures,
      RefundBook refunds,
      RazorpayRefunds razorpayRefunds,
      ApplicationEventPublisher publisher,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.events = events;
    this.attempts = attempts;
    this.gateway = gateway;
    this.captures = captures;
    this.refunds = refunds;
    this.razorpayRefunds = razorpayRefunds;
    this.publisher = publisher;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * Keeps a message whose signature fits, once. Asks nobody, so that Razorpay has its answer within milliseconds.
   *
   * @param body exactly as it came, never read and written again
   * @param signature the header X-Razorpay-Signature, or null
   * @param eventId the header X-Razorpay-Event-Id, or null
   * @throws ServiceException {@code webhook_signature_invalid}, and nothing is kept
   */
  public void receive(byte[] body, @Nullable String signature, @Nullable String eventId) {
    if (signature == null || !gateway.signedByRazorpay(body, signature)) {
      // Nothing of the message: its body, its signature and its id may hold a shopper's data or help a forger.
      LOG.atWarn()
          .addKeyValue("event", "webhook_signature_failed")
          .addKeyValue("bytes", body.length)
          .addKeyValue("signed", signature != null)
          .log("a message to the address for Razorpay is not signed with the webhook secret, and is not kept");
      throw new ServiceException(
          PaymentErrorCode.WEBHOOK_SIGNATURE_INVALID, "a message for Razorpay's address without a fitting signature");
    }
    ProviderEvent read = gateway.readEvent(body, eventId);
    Outcome outcome = outcomeOnArrival(read);
    var event =
        new NewEvent(
            read.eventId(),
            read.name(),
            body,
            read.razorpayPaymentId(),
            read.razorpayOrderId(),
            read.razorpayRefundId(),
            clock.instant().truncatedTo(ChronoUnit.MICROS),
            outcome);
    Optional<UUID> kept =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
                  Optional<UUID> id = events.keep(event);
                  // In the same transaction, so that the listener's turn is there exactly when the row is.
                  id.filter(row -> outcome == null).ifPresent(row -> publisher.publishEvent(new RazorpayEventKept(row)));
                  return id;
                }));
    kept.ifPresent(row -> told(row, read, outcome, body.length));
  }

  /** What became of it already when it came. Null when the listener has to ask Razorpay. */
  private static @Nullable Outcome outcomeOnArrival(ProviderEvent read) {
    return switch (read.kind()) {
      case UNREADABLE -> Outcome.UNREADABLE;
      case OTHER -> Outcome.KEPT;
      // Every payment of the shop's has a Razorpay order, its refunds' too.
      case PAYMENT, PAYMENT_FAILED, REFUND -> read.razorpayOrderId() == null ? Outcome.NOT_OURS : null;
    };
  }

  /** The lines about a message kept for the first time. A repeat writes none. */
  private static void told(UUID row, ProviderEvent read, @Nullable Outcome outcome, int bytes) {
    if (outcome == Outcome.UNREADABLE || read.eventId() == null) {
      // Razorpay changed what it sends, or somebody changed the header on the way: a person has to look.
      LOG.atError()
          .addKeyValue("event", "webhook_unexpected")
          .addKeyValue("paymentEvent", row)
          .addKeyValue("razorpayEvent", read.name())
          .addKeyValue("readable", outcome != Outcome.UNREADABLE)
          .addKeyValue("eventId", read.eventId() != null)
          .addKeyValue("bytes", bytes)
          .log("a message signed by Razorpay is not what Razorpay documents, and is kept for a person to look at");
    } else if (outcome == Outcome.NOT_OURS) {
      notOurs(row, read.name());
    }
  }

  private static void notOurs(UUID row, @Nullable String event) {
    LOG.atInfo()
        .addKeyValue("event", "razorpay_event_not_ours")
        .addKeyValue("paymentEvent", row)
        .addKeyValue("razorpayEvent", event)
        .log("a message of Razorpay's names no attempt of the shop, and changes nothing");
  }

  @ApplicationModuleListener(id = "payment.settle_razorpay_event", propagation = Propagation.NOT_SUPPORTED)
  void on(RazorpayEventKept kept) {
    settle(kept.event());
  }

  /**
   * Asks Razorpay about the payment that the message names, and settles it. Every step can run twice without harm,
   * so a run that broke off is simply run again. Call it with no transaction open, because it asks Razorpay.
   *
   * @throws GatewayFailure when Razorpay gives no answer, so that {@code EventRetry} hands it the message again
   */
  void settle(UUID row) {
    KeptEvent kept = events.byId(row);
    if (kept.outcome() != null) {
      return;
    }
    if (kept.razorpayRefundId() != null) {
      settleRefund(row, kept.razorpayRefundId());
      return;
    }
    // Both are there: the message is published only then.
    String paymentId = Objects.requireNonNull(kept.razorpayPaymentId(), "razorpayPaymentId");
    String orderId = Objects.requireNonNull(kept.razorpayOrderId(), "razorpayOrderId");
    Attempt attempt = attempts.byRazorpayOrder(orderId).orElse(null);
    if (attempt == null) {
      if (events.handled(row, Outcome.NOT_OURS, clock.instant())) {
        notOurs(row, kept.event());
      }
      return;
    }
    if (attempt.status() == AttemptStatus.CAPTURED && paymentId.equals(attempt.razorpayPaymentId())) {
      events.handled(row, Outcome.SETTLED, clock.instant());
      return;
    }
    if (!FAILED.equals(kept.event())) {
      // As the page's report does: a signed message about this Razorpay order says that money is on its way.
      transaction.execute(status -> attempts.authorized(attempt.id(), paymentId));
    }
    ProviderPayment said;
    try {
      said = gateway.fetchPayment(paymentId);
    } catch (GatewayFailure failed) {
      LOG.atWarn()
          .addKeyValue("event", "payment_not_checked")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("paymentEvent", row)
          .addKeyValue("failure", failed.kind().name())
          .log("Razorpay did not say what became of a payment that its message names, and is asked again later");
      throw failed;
    }
    captures.settle(attempt, said);
    events.handled(row, Outcome.SETTLED, clock.instant());
  }

  /**
   * Asks Razorpay about the refund that a message names, and writes it when it is one of the shop's: found by
   * Razorpay's id, or by its receipt when the request that made it got no answer.
   */
  private void settleRefund(UUID row, String razorpayRefundId) {
    ProviderRefund said;
    try {
      said = gateway.fetchRefund(razorpayRefundId);
    } catch (GatewayFailure failed) {
      LOG.atWarn()
          .addKeyValue("event", "refund_not_checked")
          .addKeyValue("paymentEvent", row)
          .addKeyValue("razorpayRefundId", razorpayRefundId)
          .addKeyValue("failure", failed.kind().name())
          .log("Razorpay did not say what became of a refund that its message names, and is asked again later");
      throw failed;
    }
    Optional<Refund> ours =
        refunds
            .byRazorpayId(said.id())
            .or(() -> receiptOf(said).flatMap(receipt -> refunds.byReceipt(receipt, said.razorpayPaymentId())));
    if (ours.isEmpty()) {
      // Such as Razorpay's own refund of money that nobody captured in time (#143).
      if (events.handled(row, Outcome.KEPT, clock.instant())) {
        LOG.atInfo()
            .addKeyValue("event", "razorpay_refund_not_ours")
            .addKeyValue("paymentEvent", row)
            .addKeyValue("razorpayRefundId", said.id())
            .log("a message of Razorpay's names a refund that the shop did not ask for, and changes nothing");
      }
      return;
    }
    razorpayRefunds.write(ours.get(), said);
    events.handled(row, Outcome.SETTLED, clock.instant());
  }

  /** The shop's id of a refund, which it sends as the receipt. Empty for any other receipt. */
  private static Optional<UUID> receiptOf(ProviderRefund said) {
    if (said.receipt() == null) {
      return Optional.empty();
    }
    try {
      UUID id = UUID.fromString(said.receipt());
      return id.toString().equals(said.receipt()) ? Optional.of(id) : Optional.empty();
    } catch (IllegalArgumentException notOurs) {
      return Optional.empty();
    }
  }
}
