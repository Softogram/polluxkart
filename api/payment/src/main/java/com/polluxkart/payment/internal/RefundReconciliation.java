package com.polluxkart.payment.internal;

import com.polluxkart.payment.internal.RefundWatch.Heard;
import com.polluxkart.payment.internal.persistence.RefundBook;
import com.polluxkart.payment.internal.persistence.RefundBook.Refund;
import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Finishes every refund (#145). A refund whose request got no answer is found among its payment's refunds by its
 * receipt, and asked for once more with the same idempotency key only when it is not there; a pending one is asked
 * about until Razorpay says that it was processed or failed. It counts the refunds that wait longer than the shop
 * promises, for the alarm. It never asks for a refund that the shop did not write. The design:
 * docs/design/low-level/issue-145-refunds.md.
 *
 * <p>Razorpay is asked with no transaction open. The job takes one refund at a time with a lease instead ({@link
 * RefundBook#claim}), and a write changes nothing when a message or a request wrote it first.
 */
@Component
class RefundReconciliation implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(RefundReconciliation.class);

  private final RefundBook book;
  private final RazorpayRefunds razorpay;
  private final Clock clock;

  RefundReconciliation(RefundBook book, RazorpayRefunds razorpay, Clock clock) {
    this.book = book;
    this.razorpay = razorpay;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "refund_reconciliation";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(5);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  /**
   * Looks at every refund that is due, once. A look that breaks off ends the run, and {@code JobRunner} writes why. The
   * refund keeps its lease, so the next runs take the others first, and the one after the lease takes it again.
   *
   * @return the refunds that ended in this run
   */
  @Override
  public int run() {
    Instant started = clock.instant();
    Map<Heard, Integer> looks = new EnumMap<>(Heard.class);
    Optional<UUID> next;
    while ((next = book.claim(started, clock.instant().plus(RefundWatch.LEASE))).isPresent()) {
      looks.merge(lookAt(next.get(), started), 1, Integer::sum);
    }
    return outcomeOf(looks, book.waitingSince(RefundWatch.waitingIfAskedBefore(started)));
  }

  private Heard lookAt(UUID id, Instant started) {
    Refund refund = book.byId(id);
    Heard heard =
        switch (refund.status()) {
          // Its request may have reached Razorpay, so it is looked for before it is asked for again.
          case REQUESTED -> razorpay.ask(refund, true);
          case PENDING -> razorpay.follow(refund);
          case PROCESSED, FAILED, REFUSED -> Heard.ENDED;
        };
    Instant at = RefundWatch.next(heard, started, refund.requestedAt());
    if (at == null) {
      return heard;
    }
    if (!at.isAfter(started)) {
      // The claim would take the refund again in this run, and Razorpay would be asked about it in a loop that nothing
      // stops. Ending the run leaves the refund its lease, and job_failed says why every 5 minutes.
      throw new IllegalStateException(
          "the next look at refund " + id + " must come after the run that began at " + started);
    }
    book.lookAgainAt(id, at);
    return heard;
  }

  private static int outcomeOf(Map<Heard, Integer> looks, int waiting) {
    int ended = looks.getOrDefault(Heard.ENDED, 0);
    if (!looks.isEmpty()) {
      LOG.atInfo()
          .addKeyValue("event", "refunds_reconciled")
          .addKeyValue("looked", looks.values().stream().mapToInt(Integer::intValue).sum())
          .addKeyValue("ended", ended)
          .addKeyValue("pending", looks.getOrDefault(Heard.PENDING, 0))
          .addKeyValue("noAnswer", looks.getOrDefault(Heard.NO_ANSWER, 0))
          .log("asked Razorpay about the refunds that are not finished");
    }
    if (waiting > 0) {
      LOG.atWarn()
          .addKeyValue("event", "refunds_waiting")
          .addKeyValue("count", waiting)
          .log("some refunds are not processed 2 days after they were asked, and a person looks at them");
    }
    return ended;
  }
}
