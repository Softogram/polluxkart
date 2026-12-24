package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundRequested;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.internal.RefundWatch.Heard;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.payment.internal.persistence.RefundBook;
import com.polluxkart.payment.internal.persistence.RefundBook.Captured;
import com.polluxkart.payment.internal.persistence.RefundBook.Refund;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Refunds of captured attempts (#145): {@code PaymentApi.refund} and what it reads. A short transaction writes the
 * refund under a hold of its attempt, Razorpay is asked with none open, and what it says is written by {@link
 * RazorpayRefunds}. The design: docs/design/low-level/issue-145-refunds.md.
 */
@Component
class Refunds {

  private static final Logger LOG = LoggerFactory.getLogger(Refunds.class);

  private final RefundBook book;
  private final PaymentAttempts attempts;
  private final RazorpayRefunds razorpay;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Refunds(
      RefundBook book,
      PaymentAttempts attempts,
      RazorpayRefunds razorpay,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.book = book;
    this.attempts = attempts;
    this.razorpay = razorpay;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /** What the first transaction decided: an answer straight away, or a new refund to ask Razorpay for. */
  private record Claim(@Nullable RefundAnswer answer, @Nullable Refund written) {}

  RefundAnswer refund(RefundPayment command) {
    Claim claim = Objects.requireNonNull(transaction.execute(status -> claim(command)));
    if (claim.answer() != null) {
      return claim.answer();
    }
    Refund written = Objects.requireNonNull(claim.written());
    Instant look = clock.instant();
    Heard heard = razorpay.ask(written, false);
    if (heard == Heard.PENDING) {
      book.lookAgainAt(written.id(), Objects.requireNonNull(RefundWatch.next(heard, look, written.requestedAt())));
    }
    // With no answer, the job takes it when this request's lease ends, and looks for it by its receipt first.
    return new RefundAnswer(RefundOutcome.ASKED, saved(book.byId(written.id())));
  }

  /** In the first transaction, under the hold of the attempt's row. */
  private Claim claim(RefundPayment command) {
    Optional<Captured> held = book.holdCaptured(command.payment(), command.order().value());
    if (held.isEmpty()) {
      return new Claim(new RefundAnswer(RefundOutcome.NOT_CAPTURED, null), null);
    }
    Captured attempt = held.get();
    Optional<Refund> earlier = book.byKey(attempt.id(), command.key());
    if (earlier.isPresent()) {
      Refund refund = earlier.get();
      boolean same = refund.amount().equals(command.amount()) && refund.reason() == command.reason();
      return new Claim(
          same
              ? new RefundAnswer(RefundOutcome.ASKED, saved(refund))
              : new RefundAnswer(RefundOutcome.KEY_USED, null),
          null);
    }
    List<RefundLimit.Given> given =
        book.ofAttempt(attempt.id()).stream()
            .map(refund -> new RefundLimit.Given(refund.amount(), refund.status()))
            .toList();
    if (!RefundLimit.fits(attempt.amount(), given, command.amount())) {
      LOG.atWarn()
          .addKeyValue("event", "refund_too_much")
          .addKeyValue("orderId", attempt.orderId())
          .addKeyValue("attempt", attempt.attempt())
          .addKeyValue("paise", command.amount().paise())
          .addKeyValue("leftPaise", RefundLimit.left(attempt.amount(), given).paise())
          .log("a refund was asked for more than is left of what Razorpay took, and nothing is written");
      return new Claim(new RefundAnswer(RefundOutcome.TOO_MUCH, null), null);
    }
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Refund written =
        book.add(attempt, command.key(), command.amount(), command.reason(), now, now.plus(RefundWatch.LEASE));
    events.publishEvent(
        new RefundRequested(
            command.order(), attempt.id(), written.id(), written.amount(), written.reason(), written.requestedAt()));
    LOG.atInfo()
        .addKeyValue("event", "refund_requested")
        .addKeyValue("orderId", attempt.orderId())
        .addKeyValue("attempt", attempt.attempt())
        .addKeyValue("refundId", written.id())
        .addKeyValue("paise", written.amount().paise())
        .addKeyValue("reason", written.reason().name())
        .log("a refund is written down, and Razorpay is asked for it");
    return new Claim(null, written);
  }

  /** The attempts of an order whose money Razorpay took, the oldest first. */
  List<PaymentCaptured> taken(OrderId order) {
    return attempts.of(List.of(order.value())).stream()
        .filter(attempt -> attempt.status() == AttemptStatus.CAPTURED)
        .map(attempt -> Objects.requireNonNull(Captures.answerOf(attempt).captured()))
        .toList();
  }

  List<SavedRefund> refundsOf(List<OrderId> orders) {
    return book.ofOrders(orders.stream().map(OrderId::value).toList()).stream().map(Refunds::saved).toList();
  }

  static SavedRefund saved(Refund refund) {
    return new SavedRefund(
        refund.id(),
        new OrderId(refund.orderId()),
        refund.paymentId(),
        refund.attempt(),
        refund.amount(),
        refund.reason(),
        refund.status(),
        refund.requestedAt(),
        refund.razorpayRefundId(),
        refund.endedAt());
  }
}
