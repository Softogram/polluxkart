package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.RefundProcessed;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.internal.PaymentGateway.ProviderRefund;
import com.polluxkart.payment.internal.RefundWatch.Heard;
import com.polluxkart.payment.internal.persistence.RefundBook;
import com.polluxkart.payment.internal.persistence.RefundBook.Refund;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What Razorpay does with the shop's refunds (#145), asked with no transaction open and written down as it is heard.
 * The request that wrote a refund asks for it once ({@link Refunds}); the job {@code refund_reconciliation} and
 * Razorpay's messages finish it. All three write here, so whoever hears an end first writes it, and the others change
 * nothing.
 */
@Component
class RazorpayRefunds {

  private static final Logger LOG = LoggerFactory.getLogger(RazorpayRefunds.class);

  private final RefundBook book;
  private final PaymentGateway gateway;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  RazorpayRefunds(
      RefundBook book,
      PaymentGateway gateway,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.book = book;
    this.gateway = gateway;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * Asks Razorpay to make a refund that the shop wrote down and holds the lease of.
   *
   * @param maybeAskedBefore whether a request for it may have reached Razorpay before. Then Razorpay is first asked
   *     for the payment's refunds, and one with this refund's receipt is the one, so nothing is sent
   */
  Heard ask(Refund refund, boolean maybeAskedBefore) {
    if (maybeAskedBefore) {
      List<ProviderRefund> made;
      try {
        made = gateway.refundsOf(refund.razorpayPaymentId());
      } catch (GatewayFailure failed) {
        return notChecked(refund, failed);
      }
      String receipt = refund.id().toString();
      for (ProviderRefund each : made) {
        if (receipt.equals(each.receipt())) {
          return write(refund, each);
        }
      }
    }
    ProviderRefund said;
    try {
      said = gateway.refund(refund.razorpayPaymentId(), refund.amount(), refund.id());
    } catch (GatewayFailure failed) {
      if (failed.kind() != GatewayFailure.Kind.REFUSED) {
        // It may have been made after all: the next look finds it by its receipt before it asks again.
        return notChecked(refund, failed);
      }
      if (Boolean.TRUE.equals(transaction.execute(status -> book.refused(refund.id(), now())))) {
        LOG.atError()
            .addKeyValue("event", "refund_refused")
            .addKeyValue("orderId", refund.orderId())
            .addKeyValue("attempt", refund.attempt())
            .addKeyValue("refundId", refund.id())
            .addKeyValue("paise", refund.amount().paise())
            .log(
                "Razorpay refused to make a refund: the shopper is still owed the money, and a person gives it back"
                    + " in Razorpay's dashboard");
      }
      return Heard.ENDED;
    }
    return write(refund, said);
  }

  /** Asks Razorpay what became of a refund that it made. */
  Heard follow(Refund refund) {
    String id = Objects.requireNonNull(refund.razorpayRefundId(), "only a refund that Razorpay made can be followed");
    ProviderRefund said;
    try {
      said = gateway.fetchRefund(id);
    } catch (GatewayFailure failed) {
      return notChecked(refund, failed);
    }
    return write(refund, said);
  }

  /**
   * Writes what Razorpay said of one of the shop's refunds, once: {@code PENDING} from {@code REQUESTED}, and {@code
   * PROCESSED} or {@code FAILED} from either. A refund that becomes {@code PROCESSED} publishes {@link RefundProcessed}
   * in the same transaction.
   *
   * @param said by Razorpay itself, never by a browser or a message
   * @return {@code NO_ANSWER} when Razorpay names it with another payment, amount, currency or id than the shop's, or
   *     ended in another way than the shop wrote: nothing is written, and a person looks
   */
  Heard write(Refund refund, ProviderRefund said) {
    if (!said.razorpayPaymentId().equals(refund.razorpayPaymentId())
        || said.paise() != refund.amount().paise()
        || !"INR".equals(said.currency())
        || (refund.razorpayRefundId() != null && !refund.razorpayRefundId().equals(said.id()))) {
      return differs(refund, said, "Razorpay names a refund of the shop's with another payment, amount or id");
    }
    Instant now = now();
    return switch (said.state()) {
      case PENDING -> {
        transaction.execute(status -> book.pending(refund.id(), said.id()));
        RefundStatus kept = book.byId(refund.id()).status();
        // Processed or failed since this look asked: what was heard is older than what is written.
        yield switch (kept) {
          case REQUESTED, PENDING -> Heard.PENDING;
          case PROCESSED, FAILED -> Heard.ENDED;
          case REFUSED -> differs(refund, said, "Razorpay made a refund that the shop wrote as refused");
        };
      }
      case PROCESSED -> {
        boolean first =
            Boolean.TRUE.equals(
                transaction.execute(
                    status -> {
                      if (!book.processed(refund.id(), said.id(), now)) {
                        return false;
                      }
                      events.publishEvent(
                          new RefundProcessed(
                              new OrderId(refund.orderId()), refund.paymentId(), refund.id(), refund.amount(), now));
                      return true;
                    }));
        if (first) {
          LOG.atInfo()
              .addKeyValue("event", "refund_processed")
              .addKeyValue("orderId", refund.orderId())
              .addKeyValue("attempt", refund.attempt())
              .addKeyValue("refundId", refund.id())
              .addKeyValue("razorpayRefundId", said.id())
              .log("Razorpay sent a refund's money back");
          yield Heard.ENDED;
        }
        yield endedAs(refund, said, RefundStatus.PROCESSED);
      }
      case FAILED -> {
        if (Boolean.TRUE.equals(transaction.execute(status -> book.failed(refund.id(), said.id(), now)))) {
          LOG.atError()
              .addKeyValue("event", "refund_failed")
              .addKeyValue("orderId", refund.orderId())
              .addKeyValue("attempt", refund.attempt())
              .addKeyValue("refundId", refund.id())
              .addKeyValue("razorpayRefundId", said.id())
              .log(
                  "a refund failed at Razorpay: the shopper is still owed the money, and a person gives it back in"
                      + " Razorpay's dashboard");
          yield Heard.ENDED;
        }
        yield endedAs(refund, said, RefundStatus.FAILED);
      }
    };
  }

  /** A write that changed nothing: fine when the refund ended so before, and a matter for a person otherwise. */
  private Heard endedAs(Refund refund, ProviderRefund said, RefundStatus expected) {
    RefundStatus kept = book.byId(refund.id()).status();
    return kept == expected ? Heard.ENDED : differs(refund, said, "Razorpay says that a refund ended in another way");
  }

  private static Heard differs(Refund refund, ProviderRefund said, String what) {
    LOG.atError()
        .addKeyValue("event", "refund_differs")
        .addKeyValue("orderId", refund.orderId())
        .addKeyValue("attempt", refund.attempt())
        .addKeyValue("refundId", refund.id())
        .addKeyValue("razorpayRefundId", said.id())
        .addKeyValue("razorpayState", said.state().name())
        .log(what + ", and nothing is written");
    return Heard.NO_ANSWER;
  }

  private static Heard notChecked(Refund refund, GatewayFailure failed) {
    LOG.atWarn()
        .addKeyValue("event", "refund_not_checked")
        .addKeyValue("orderId", refund.orderId())
        .addKeyValue("attempt", refund.attempt())
        .addKeyValue("refundId", refund.id())
        .addKeyValue("failure", failed.kind().name())
        .log("Razorpay did not say what became of a refund, and is asked again later");
    return Heard.NO_ANSWER;
  }

  /** As the database keeps it, so that the event and every later answer name the same moment. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
