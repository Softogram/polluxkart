package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.payment.internal.RefundJob.A_SECOND;
import static com.polluxkart.payment.internal.RefundJob.LEASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.order.internal.Refunding.Facts;
import com.polluxkart.order.internal.Refunding.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.internal.RefundJob;
import com.polluxkart.payment.internal.RefundJob.Kept;
import com.polluxkart.shared.Money;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Refunds when something goes wrong (#145): Razorpay makes the refund and the answer never comes, the program stops
 * between writing a refund and asking for it, Razorpay is busy, refuses, or says that a refund failed. Each ends with
 * at most one refund at the stand-in, and none is made twice. The ids are those of
 * docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RefundFailuresTest {

  /** Longer than the shop waits for an answer in the tests, 2 seconds. */
  private static final int LONGER_THAN_THE_SHOP_WAITS = 3_000;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private PaymentApi payments;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Refunding refunding;
  private RefundJob job;
  private Messages messages;

  @BeforeEach
  void aJobThatTookWhatOthersLeft() {
    refunding = new Refunding(shop, people, port);
    messages = new Messages(port, database);
    job = new RefundJob(shop);
    job.takeWhatOthersLeft();
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
    job.mendAll();
  }

  /** F1 */
  @Test
  void aRefundWhoseAnswerNeverCameIsFoundByItsReceipt(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.fault("POST", "/v1/payments/*/refund", Map.of("delay_ms", LONGER_THAN_THE_SHOP_WAITS, "times", 1));

    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();

    assertThat(refund.status()).isEqualTo(RefundStatus.REQUESTED);
    assertThat(Logs.withEvent(output, "refund_not_checked"))
        .anySatisfy(line -> assertThat(line.path("failure").asString()).isEqualTo("TIMED_OUT"));
    awaitTheStandIn(paid, 1);
    assertThat(refunding.factsOf(paid).payment()).isEqualTo("REFUND_PENDING");

    job.runAt(refund.requestedAt().plus(LEASE).minus(A_SECOND));
    assertThat(job.keptOf(refund.id()).status()).as("its lease holds").isEqualTo("REQUESTED");
    job.runAt(refund.requestedAt().plus(LEASE).plus(A_SECOND));

    assertThat(job.listsAskedOf(paid.razorpayPayment())).isEqualTo(1);
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).as("found, so not asked for again").isZero();
    assertThat(job.keptOf(refund.id())).isEqualTo(new Kept("PROCESSED", madeFor(paid), null));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
  }

  /** F2 */
  @Test
  void aRefundThatWasWrittenAndNeverAskedForIsAskedForOnce() {
    Paid paid = refunding.cancelled();
    Instant due = Instant.now().minusSeconds(1);
    UUID refund = job.writtenOnly(paid.attempt(), paid.order().id().value(), new Money(TOTAL), due);

    job.runAt(Instant.now());

    assertThat(job.listsAskedOf(paid.razorpayPayment())).isEqualTo(1);
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).isEqualTo(1);
    assertThat(job.keptOf(refund).status()).isEqualTo("PROCESSED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment()))
        .singleElement()
        .satisfies(made -> assertThat(made.path("idempotency_key").asString()).isEqualTo(refund.toString()));

    job.runAt(Instant.now().plus(Duration.ofDays(1)));
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).as("never again").isEqualTo(1);
  }

  /** F8: Razorpay lists every refund of the payment, and only the one with this receipt is this one. */
  @Test
  void aRefundIsToldApartFromAnEarlierOneOfItsPayment() {
    Paid paid = refunding.cancelled();
    assertThat(refunding.refund(paid, 1_000_000, UUID.randomUUID()).refund().status()).isEqualTo(RefundStatus.PROCESSED);
    UUID rest =
        job.writtenOnly(
            paid.attempt(), paid.order().id().value(), new Money(TOTAL - 1_000_000), Instant.now().minusSeconds(1));

    job.runAt(Instant.now());

    assertThat(job.listsAskedOf(paid.razorpayPayment())).isEqualTo(1);
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).as("the earlier one is not this one").isEqualTo(1);
    assertThat(job.keptOf(rest).status()).isEqualTo("PROCESSED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(2);
  }

  /** F3 */
  @Test
  void aBusyRazorpayIsAskedAgainLater(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.fault("POST", "/v1/payments/*/refund", Map.of("status", 503, "times", 3));

    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();

    assertThat(refund.status()).isEqualTo(RefundStatus.REQUESTED);
    assertThat(Logs.withEvent(output, "refund_not_checked"))
        .anySatisfy(line -> assertThat(line.path("failure").asString()).isEqualTo("BUSY"));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();

    job.runAt(refund.requestedAt().plus(LEASE).plus(A_SECOND));

    assertThat(job.keptOf(refund.id()).status()).isEqualTo("PROCESSED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** F4 */
  @Test
  void aRefundThatRazorpayRefusesEndsAndTheAmountCanBeAskedAgain(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    // Somebody gave all of it back in Razorpay's dashboard, so Razorpay refuses another refund.
    RazorpayStandIn.api("POST", "/v1/payments/" + paid.razorpayPayment() + "/refund", Map.of());

    SavedRefund refused = refunding.refundAll(paid, UUID.randomUUID()).refund();

    assertThat(refused.status()).isEqualTo(RefundStatus.REFUSED);
    assertThat(refused.razorpayRefundId()).isNull();
    assertThat(Logs.withEvent(output, "refund_refused"))
        .anySatisfy(line -> assertThat(line.path("refundId").asString()).isEqualTo(refused.id().toString()));
    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUND_PENDING", List.of(TOTAL + " REFUSED"), 0));
    assertThat(refunding.refundAll(paid, UUID.randomUUID()).outcome())
        .as("a refused refund gave nothing back")
        .isEqualTo(RefundOutcome.ASKED);
  }

  /** F5 */
  @Test
  void aRefundThatFailsLeavesTheOrderWaitingForAPerson(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();

    RazorpayStandIn.control("POST", "/_stub/refunds/" + refund.razorpayRefundId() + "/settle", Map.of("status", "failed"));
    assertThat(messages.post(Messages.of(paid.razorpayPayment(), "refund.failed")).status()).isEqualTo(200);

    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUND_PENDING", List.of(TOTAL + " FAILED"), 0));
    assertThat(Logs.withEvent(output, "refund_failed"))
        .anySatisfy(line -> assertThat(line.path("refundId").asString()).isEqualTo(refund.id().toString()));
  }

  /** F6 */
  @Test
  void noRefundIsAskedForInsideAnOpenTransaction() {
    Paid paid = refunding.cancelled();
    var command =
        new RefundPayment(paid.order().id(), paid.attempt(), new Money(TOTAL), RefundReason.CANCELLED, UUID.randomUUID());

    assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(open -> payments.refund(command)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");

    assertThat(refunding.factsOf(paid).refunds()).isEmpty();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
  }

  /** F7 */
  @Test
  void aRefundThatRazorpayNamesWithAnotherAmountIsWrittenByNobody(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    Instant due = Instant.now().minusSeconds(1);
    UUID refund = job.writtenOnly(paid.attempt(), paid.order().id().value(), new Money(TOTAL), due);
    // A refund with the shop's receipt, of another amount, as a mistake somewhere else would make.
    RazorpayStandIn.api(
        "POST", "/v1/payments/" + paid.razorpayPayment() + "/refund", Map.of("amount", 100_000, "receipt", refund.toString()));

    Instant run = Instant.now();
    job.runAt(run);

    assertThat(job.keptOf(refund).status()).isEqualTo("REQUESTED");
    assertThat(job.keptOf(refund).next()).isAfter(job.clock.instant());
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).isZero();
    assertThat(Logs.withEvent(output, "refund_differs"))
        .anySatisfy(line -> assertThat(line.path("refundId").asString()).isEqualTo(refund.toString()));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** F9: Razorpay says that a pending refund of the shop's was processed, but names another payment with it. */
  @Test
  void aRefundThatRazorpayNamesWithAnotherPaymentIsWrittenByNobody(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();
    RazorpayStandIn.control("POST", "/_stub/refunds/" + refund.razorpayRefundId() + "/settle", Map.of("status", "processed"));
    job.misnameThePaymentOf(refund.razorpayRefundId());

    job.runAt(job.keptOf(refund.id()).next());

    assertThat(job.looksAt(refund.razorpayRefundId())).isEqualTo(1);
    assertThat(job.keptOf(refund.id()).status()).isEqualTo("PENDING");
    assertThat(Logs.withEvent(output, "refund_differs"))
        .anySatisfy(line -> assertThat(line.path("refundId").asString()).isEqualTo(refund.id().toString()));
    assertThat(refunding.factsOf(paid).payment()).isEqualTo("REFUND_PENDING");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The stand-in answers a request that waited after the shop stopped waiting. */
  private static void awaitTheStandIn(Paid paid, int refunds) {
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> RazorpayStandIn.refunds(paid.razorpayPayment()).size() == refunds);
  }

  private static String madeFor(Paid paid) {
    return RazorpayStandIn.refunds(paid.razorpayPayment()).getFirst().path("id").asString();
  }
}
