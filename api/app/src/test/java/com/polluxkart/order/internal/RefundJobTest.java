package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.payment.internal.RefundJob.A_SECOND;
import static com.polluxkart.payment.internal.RefundJob.LEASE;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.JobRuns;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.order.internal.Refunding.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.internal.RefundJob;
import com.polluxkart.payment.internal.RefundJob.Kept;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.Money;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The job refund_reconciliation (#145): which refunds it takes, how often it asks Razorpay about a pending one, what it
 * counts for the alarm, and what a look that breaks off leaves. Messages of Razorpay are never posted here, so only the
 * job finishes a refund. The ids are those of docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RefundJobTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private List<Job> jobs;

  private Refunding refunding;
  private RefundJob job;

  @BeforeEach
  void aJobThatTookWhatOthersLeft() {
    refunding = new Refunding(shop, people, port);
    job = new RefundJob(shop);
    job.takeWhatOthersLeft();
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
    job.mendAll();
  }

  /** J1 */
  @Test
  void onlyARefundWhoseLeaseEndedIsTaken() {
    Paid leased = refunding.cancelled();
    Paid due = refunding.cancelled();
    Instant now = Instant.now();
    UUID held = job.writtenOnly(leased.attempt(), leased.order().id().value(), new Money(TOTAL), now.plus(LEASE));
    UUID free = job.writtenOnly(due.attempt(), due.order().id().value(), new Money(TOTAL), now.minus(A_SECOND));

    job.runAt(now);

    assertThat(job.listsAskedOf(leased.razorpayPayment())).isZero();
    assertThat(job.keptOf(held).status()).isEqualTo("REQUESTED");
    assertThat(job.listsAskedOf(due.razorpayPayment())).isEqualTo(1);
    assertThat(job.keptOf(free).status()).isEqualTo("PROCESSED");
  }

  /** J2 */
  @Test
  void aPendingRefundIsAskedAboutAtItsTimesUntilItEnds() {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();
    String id = refund.razorpayRefundId();
    Instant first = job.keptOf(refund.id()).next();
    assertThat(first).isBetween(refund.requestedAt().plus(Duration.ofMinutes(15)), Instant.now().plus(Duration.ofMinutes(15)));

    job.runAt(first.minus(A_SECOND));
    assertThat(job.looksAt(id)).isZero();
    job.runAt(first);
    assertThat(job.looksAt(id)).isEqualTo(1);
    Kept still = job.keptOf(refund.id());
    assertThat(still.status()).isEqualTo("PENDING");
    // A quarter of its age, but never sooner than 15 minutes.
    assertThat(still.next()).isEqualTo(first.plus(Duration.ofMinutes(15)));

    Instant hoursLater = refund.requestedAt().plus(Duration.ofHours(8));
    job.runAt(hoursLater);
    assertThat(job.looksAt(id)).isEqualTo(2);
    assertThat(job.keptOf(refund.id()).next()).isEqualTo(hoursLater.plus(Duration.ofHours(2)));

    RazorpayStandIn.control("POST", "/_stub/refunds/" + id + "/settle", Map.of("status", "processed"));
    job.runAt(hoursLater.plus(Duration.ofHours(2)));
    assertThat(job.looksAt(id)).isEqualTo(3);
    assertThat(job.keptOf(refund.id())).isEqualTo(new Kept("PROCESSED", id, null));
    assertThat(refunding.factsOf(paid).payment()).isEqualTo("REFUNDED");

    job.runAt(hoursLater.plus(Duration.ofDays(30)));
    assertThat(job.looksAt(id)).as("never again").isEqualTo(3);
  }

  /** J3 */
  @Test
  void aRefundThatWaitsTwoDaysIsCounted(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();

    job.runAt(refund.requestedAt().plus(Duration.ofDays(2)).minus(A_SECOND));
    int before = Logs.withEvent(output, "refunds_waiting").size();
    job.runAt(refund.requestedAt().plus(Duration.ofDays(2)).plus(Duration.ofHours(7)));

    List<JsonNode> waiting = Logs.withEvent(output, "refunds_waiting");
    assertThat(waiting).hasSizeGreaterThan(before);
    assertThat(waiting.getLast().path("level").asString()).isEqualTo("WARN");
    assertThat(waiting.getLast().path("count").asInt()).isPositive();
    Logs.assertNeverMention(waiting.getLast().toString(), paid.razorpayPayment(), refund.razorpayRefundId());
  }

  /** J4: a look that breaks off ends the run, and the refund keeps its lease. */
  @Test
  void aLookThatBreaksOffEndsTheRunAndTheRefundKeepsItsLease(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    UUID refund = job.writtenOnly(paid.attempt(), paid.order().id().value(), new Money(TOTAL), Instant.now().minus(A_SECOND));
    job.breakOn(paid.razorpayPayment());
    Instant run = Instant.now().truncatedTo(ChronoUnit.MICROS);
    job.clock.advance(Duration.between(job.clock.instant(), run));

    JobRuns.runAsScheduled(job.job(), database);

    assertThat(Logs.withEvent(output, "job_failed"))
        .anySatisfy(line -> assertThat(line.path("job").asString()).isEqualTo("refund_reconciliation"));
    assertThat(job.keptOf(refund)).isEqualTo(new Kept("REQUESTED", null, run.plus(LEASE)));
    job.mendAll();
    job.runAt(run.plus(LEASE).minus(A_SECOND));
    assertThat(job.keptOf(refund).status()).isEqualTo("REQUESTED");
    job.runAt(run.plus(LEASE));
    assertThat(job.keptOf(refund).status()).isEqualTo("PROCESSED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** J5: the job of the running shop, with its name, its times, and its lines. */
  @Test
  void theShopLooksEveryFiveMinutes(CapturedOutput output) {
    Job reconciliation =
        jobs.stream().filter(one -> one.name().equals("refund_reconciliation")).findFirst().orElseThrow();
    assertThat(reconciliation.every()).isEqualTo(Duration.ofMinutes(5));
    assertThat(reconciliation.atMost()).isEqualTo(Duration.ofMinutes(5));
    Paid paid = refunding.cancelled();
    UUID refund = job.writtenOnly(paid.attempt(), paid.order().id().value(), new Money(TOTAL), Instant.now().minus(A_SECOND));

    JobRuns.runAsScheduled(reconciliation, database);

    assertThat(job.keptOf(refund).status()).isEqualTo("PROCESSED");
    assertThat(Logs.withEvent(output, "refunds_reconciled")).isNotEmpty();
    assertThat(Logs.withEvent(output, "job_succeeded"))
        .anySatisfy(line -> assertThat(line.path("job").asString()).isEqualTo("refund_reconciliation"));
  }
}
