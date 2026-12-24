package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.TOTAL;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.order.internal.Refunding.Facts;
import com.polluxkart.order.internal.Refunding.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.shared.Money;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Refunds (#145): what a caller gets when it asks payment to give money back, what the stand-in of Razorpay made, and
 * what follows for the order through order's own listeners. The stand-in sends no message by itself in these tests,
 * so a test posts each one when it wants. The ids are those of docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RefundTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private PaymentApi payments;
  @Autowired private JdbcTemplate database;

  private Refunding refunding;
  private Messages messages;

  @BeforeEach
  void shoppersWhoPaid() {
    refunding = new Refunding(shop, people, port);
    messages = new Messages(port, database);
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  /** R1 */
  @Test
  void allOfACancelledOrderGoesBackAtOnce(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    UUID key = UUID.randomUUID();

    RefundAnswer answer = refunding.refundAll(paid, key);

    assertThat(answer.outcome()).isEqualTo(RefundOutcome.ASKED);
    SavedRefund refund = answer.refund();
    assertThat(refund.status()).isEqualTo(RefundStatus.PROCESSED);
    assertThat(refund.amount()).isEqualTo(new Money(TOTAL));
    assertThat(refund.reason()).isEqualTo(RefundReason.CANCELLED);
    assertThat(refund.payment()).isEqualTo(paid.attempt());
    assertThat(refund.attempt()).isEqualTo(1);
    assertThat(refund.endedAt()).isNotNull();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment()))
        .singleElement()
        .satisfies(
            made -> {
              assertThat(made.path("id").asString()).isEqualTo(refund.razorpayRefundId());
              assertThat(made.path("amount").asLong()).isEqualTo(TOTAL);
              assertThat(made.path("receipt").asString()).isEqualTo(refund.id().toString());
              assertThat(made.path("idempotency_key").asString()).isEqualTo(refund.id().toString());
              assertThat(made.path("speed_requested").asString()).isEqualTo("normal");
            });
    assertThat(refunding.factsOf(paid))
        .isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
    assertThat(refunding.published("order.note_refund_requested", paid)).isEqualTo(1);
    assertThat(refunding.published("order.note_refund_processed", paid)).isEqualTo(1);
    assertThat(refunding.published("order.refund_processed_email", paid)).isEqualTo(1);
    assertThat(Logs.withEvent(output, "refund_requested"))
        .anySatisfy(line -> assertThat(line.path("refundId").asString()).isEqualTo(refund.id().toString()));
    assertThat(Logs.withEvent(output, "refund_processed"))
        .anySatisfy(line -> assertThat(line.path("razorpayRefundId").asString()).isEqualTo(refund.razorpayRefundId()));
  }

  /** R2 */
  @Test
  void aPendingRefundEndsWhenRazorpaySaysThatItWasProcessed() {
    Paid paid = refunding.cancelled();
    pendingAt(paid);

    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();

    assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
    assertThat(refund.razorpayRefundId()).isNotNull();
    assertThat(refunding.factsOf(paid))
        .isEqualTo(new Facts("CANCELLED", "REFUND_PENDING", List.of(TOTAL + " PENDING"), 0));

    settle(refund, "processed");
    assertThat(messages.post(Messages.of(paid.razorpayPayment(), "refund.processed")).status()).isEqualTo(200);

    assertThat(refunding.factsOf(paid))
        .isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
  }

  /** R3 */
  @Test
  void theSameRequestAgainGetsTheSameRefund() {
    Paid paid = refunding.cancelled();
    UUID key = UUID.randomUUID();
    SavedRefund first = refunding.refundAll(paid, key).refund();

    RefundAnswer again = refunding.refundAll(paid, key);

    assertThat(again.outcome()).isEqualTo(RefundOutcome.ASKED);
    assertThat(again.refund()).isEqualTo(first);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** R4 */
  @Test
  void aKeyNamesOneRefund() {
    Paid paid = refunding.cancelled();
    UUID key = UUID.randomUUID();
    refunding.refund(paid, 1_000_000, key);

    assertThat(refunding.refund(paid, 1_000_001, key).outcome()).isEqualTo(RefundOutcome.KEY_USED);
    assertThat(
            payments
                .refund(
                    new RefundPayment(
                        paid.order().id(), paid.attempt(), new Money(1_000_000), RefundReason.RETURNED, key))
                .outcome())
        .isEqualTo(RefundOutcome.KEY_USED);
    assertThat(refunding.factsOf(paid).refunds()).containsExactly("1000000 PROCESSED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** R5 */
  @Test
  void partsGoBackUntilNothingIsLeft() {
    Paid paid = refunding.cancelled();
    pendingAt(paid);

    SavedRefund first = refunding.refund(paid, 1_800_000, UUID.randomUUID()).refund();
    assertThat(refunding.refund(paid, 1_500_000, UUID.randomUUID()).outcome()).isEqualTo(RefundOutcome.TOO_MUCH);
    SavedRefund second = refunding.refund(paid, TOTAL - 1_800_000, UUID.randomUUID()).refund();
    assertThat(refunding.refund(paid, 100, UUID.randomUUID()).outcome()).isEqualTo(RefundOutcome.TOO_MUCH);

    settle(first, "processed");
    messages.post(Messages.of(paid.razorpayPayment(), "refund.processed"));
    assertThat(refunding.factsOf(paid).payment()).as("one is still on its way").isEqualTo("REFUND_PENDING");
    settle(second, "processed");
    messages.post(
        Messages.of(paid.razorpayPayment()).stream()
            .filter(message -> message.event().equals("refund.processed"))
            .toList()
            .getLast());
    assertThat(refunding.factsOf(paid))
        .isEqualTo(
            new Facts(
                "CANCELLED", "REFUNDED", List.of("1800000 PROCESSED", (TOTAL - 1_800_000) + " PROCESSED"), 2));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(2);
  }

  /** R6 */
  @Test
  void nothingGoesBackOfAnAttemptThatTookNothing() {
    Paid paid = refunding.cancelled();
    Paid other = refunding.cancelled();
    Placed waiting = refunding.paying.waiting(refunding.shopper);
    refunding.paying.begin(refunding.shopper, waiting);
    UUID notTaken = (UUID) refunding.paying.attemptOf(waiting, 1).get("id");

    for (RefundPayment asked :
        List.of(
            new RefundPayment(paid.order().id(), other.attempt(), new Money(100), RefundReason.CANCELLED, UUID.randomUUID()),
            new RefundPayment(paid.order().id(), UUID.randomUUID(), new Money(100), RefundReason.CANCELLED, UUID.randomUUID()),
            new RefundPayment(waiting.id(), notTaken, new Money(100), RefundReason.CANCELLED, UUID.randomUUID()))) {
      assertThat(payments.refund(asked)).isEqualTo(new RefundAnswer(RefundOutcome.NOT_CAPTURED, null));
    }
    assertThat(refunding.factsOf(paid).refunds()).isEmpty();
    assertThat(refunding.factsOf(other).refunds()).isEmpty();
  }

  /** R7: a refund of an order that goes on, such as of a second payment of it (#144), leaves it paid. */
  @Test
  void anOrderThatGoesOnStaysPaid() {
    Paid paid = refunding.paid();

    assertThat(refunding.refund(paid, 100_000, UUID.randomUUID()).refund().status()).isEqualTo(RefundStatus.PROCESSED);

    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CONFIRMED", "CAPTURED", List.of("100000 PROCESSED"), 1));
  }

  /** R8: the attempt stays captured, though Razorpay now calls its payment refunded, and nothing asks it again. */
  @Test
  void aRefundedOrderStaysPaid() {
    Paid paid = refunding.paid();
    String razorpayOrder = (String) refunding.paying.attemptOf(paid.order(), 1).get("razorpay_order_id");
    refunding.cancel(paid.order());
    refunding.refundAll(paid, UUID.randomUUID());
    assertThat(RazorpayStandIn.api("GET", "/v1/payments/" + paid.razorpayPayment(), null).json().path("status").asString())
        .isEqualTo("refunded");

    assertThat(payments.moneyOf(paid.order().id()).outcome()).isEqualTo(MoneyOutcome.TAKEN);
    assertThat(messages.post(Messages.of(paid.razorpayPayment(), "payment.captured")).status()).isEqualTo(200);
    Report report = new Report(paid.razorpayPayment(), RazorpayStandIn.signed(razorpayOrder, paid.razorpayPayment()));
    Paying.assertPaid(Paying.check(refunding.shopper, paid.order(), report));

    assertThat(refunding.paying.attemptOf(paid.order(), 1).get("status")).isEqualTo("CAPTURED");
    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
  }

  /** R9 */
  @Test
  void whatWasTakenIsWhatCanGoBack() {
    Paid paid = refunding.paid();
    Placed waiting = refunding.paying.waiting(refunding.shopper);

    List<PaymentCaptured> taken = payments.taken(paid.order().id());

    assertThat(taken)
        .singleElement()
        .satisfies(
            one -> {
              assertThat(one.order()).isEqualTo(paid.order().id());
              assertThat(one.payment()).isEqualTo(paid.attempt());
              assertThat(one.amount()).isEqualTo(new Money(TOTAL));
            });
    assertThat(payments.taken(waiting.id())).isEmpty();
  }

  /** R10 */
  @Test
  void anAdminSeesEachRefundOfAnOrder() {
    Paid paid = refunding.cancelled();
    SavedRefund refund = refunding.refund(paid, 1_000_000, UUID.randomUUID()).refund();
    String path = "/api/v1/admin/orders/" + paid.order().number();

    var answer = people.admin(port).browser().get(path);

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode refunds = JSON.readTree(answer.body()).required("refunds");
    assertThat(refunds)
        .singleElement()
        .satisfies(
            shown -> {
              assertThat(shown.path("attempt").asInt()).isEqualTo(1);
              assertThat(shown.path("amountPaise").asLong()).isEqualTo(1_000_000);
              assertThat(shown.path("reason").asString()).isEqualTo("CANCELLED");
              assertThat(shown.path("status").asString()).isEqualTo("PROCESSED");
              assertThat(shown.path("razorpayRefundId").asString()).isEqualTo(refund.razorpayRefundId());
              assertThat(shown.path("requestedAt").isString()).isTrue();
              assertThat(shown.path("endedAt").isString()).isTrue();
            });
    assertThat(people.shopper(port).browser().get(path).status()).isEqualTo(403);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The payment's next refunds begin pending at the stand-in. */
  private static void pendingAt(Paid paid) {
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
  }

  private static void settle(SavedRefund refund, String status) {
    RazorpayStandIn.control("POST", "/_stub/refunds/" + refund.razorpayRefundId() + "/settle", Map.of("status", status));
  }
}
