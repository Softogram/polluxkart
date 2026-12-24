package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.TOTAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.order.internal.Messages.Message;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Refunding.Facts;
import com.polluxkart.order.internal.Refunding.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.internal.RazorpayEventKept;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Razorpay's messages about refunds (#145): each is kept as any other, and its listener asks Razorpay about the refund
 * that it names, so a repeat changes nothing, a refund whose answer never came is found, and a refund that the shop did
 * not ask for changes nothing. The ids are those of docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RefundMessagesTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationEventPublisher publisher;
  @Autowired private PlatformTransactionManager transactions;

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

  /** M1: twice, ten times at once, and ten copies that differ in their bytes and ids: one refund processed. */
  @Test
  void aRepeatedMessageChangesNothing() throws Exception {
    Paid paid = refunding.cancelled();
    SavedRefund refund = pendingRefund(paid);
    settle(refund, "processed");
    Message processed = Messages.of(paid.razorpayPayment(), "refund.processed");

    assertThat(messages.post(processed).status()).isEqualTo(200);
    assertThat(messages.post(processed).status()).isEqualTo(200);
    assertThat(atOnce(() -> messages.post(processed).status())).containsOnly(200);
    List<Integer> copies = new ArrayList<>();
    for (int copy = 1; copy <= 10; copy++) {
      // The same message as Razorpay could send it again: another id, and the bytes of another write of it.
      Message again = Messages.signed("refund.processed", processed.body() + " ".repeat(copy));
      copies.add(messages.post(again).status());
    }

    assertThat(copies).containsOnly(200);
    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
    assertThat(refunding.published("order.note_refund_processed", paid)).isEqualTo(1);
    assertThat(messages.rowsOf(paid.razorpayPayment()))
        .filteredOn(row -> "refund.processed".equals(row.get("event")))
        .hasSize(11)
        .allSatisfy(row -> assertThat(row).containsEntry("outcome", "SETTLED"));
  }

  /** M2 */
  @Test
  void aMessageFindsARefundWhoseAnswerNeverCame() {
    Paid paid = refunding.cancelled();
    RazorpayStandIn.fault("POST", "/v1/payments/*/refund", Map.of("delay_ms", 3_000, "times", 1));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();
    assertThat(refund.status()).isEqualTo(RefundStatus.REQUESTED);
    await().atMost(Duration.ofSeconds(10)).until(() -> RazorpayStandIn.refunds(paid.razorpayPayment()).size() == 1);

    assertThat(messages.post(Messages.of(paid.razorpayPayment(), "refund.processed")).status()).isEqualTo(200);

    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** M3: Razorpay's own refund of money that nobody captured in time (#143). */
  @Test
  void aRefundThatTheShopDidNotAskForChangesNothing(CapturedOutput output) {
    Placed order = refunding.paying.waiting(refunding.shopper);
    String razorpayOrder = refunding.paying.begin(refunding.shopper, order);
    String payment = RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "authorized")).required("payment").required("id").asString();
    RazorpayStandIn.settle(payment, "refunded");

    assertThat(messages.post(Messages.of(payment, "refund.processed")).status()).isEqualTo(200);

    refunding.paying.awaitListeners();
    assertThat(messages.rowsOf(payment))
        .filteredOn(row -> "refund.processed".equals(row.get("event")))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("outcome", "KEPT"));
    assertThat(Logs.withEvent(output, "razorpay_refund_not_ours")).isNotEmpty();
    assertThat(database.queryForObject("SELECT count(*) FROM payment.refunds WHERE order_id = ?", Integer.class, order.id().value()))
        .isZero();
  }

  /** M4 */
  @Test
  void aMessageWaitsWhileRazorpayDoesNotSayWhatBecameOfItsRefund(CapturedOutput output) {
    Paid paid = refunding.cancelled();
    SavedRefund refund = pendingRefund(paid);
    settle(refund, "processed");
    RazorpayStandIn.fault("GET", "/v1/refunds/*", Map.of("status", 503, "times", 50));

    assertThat(messages.post(Messages.of(paid.razorpayPayment(), "refund.processed")).status()).isEqualTo(200);
    refunding.paying.awaitListeners();
    UUID row = refundMessageRow(paid, null);
    assertThat(Logs.withEvent(output, "refund_not_checked")).isNotEmpty();
    assertThat(refunding.factsOf(paid).payment()).isEqualTo("REFUND_PENDING");
    // The listener's run did not end, so the job event_retry hands the message to it again.
    assertThat(
            database.queryForObject(
                """
                SELECT count(*) FROM platform.event_publication
                 WHERE listener_id = 'payment.settle_razorpay_event' AND completion_date IS NULL
                   AND serialized_event LIKE ?
                """,
                Integer.class,
                "%" + row + "%"))
        .isEqualTo(1);

    RazorpayStandIn.answerAgain();
    // As the job event_retry hands it again.
    new TransactionTemplate(transactions).executeWithoutResult(open -> publisher.publishEvent(new RazorpayEventKept(row)));

    assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
    refundMessageRow(paid, "SETTLED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private SavedRefund pendingRefund(Paid paid) {
    RazorpayStandIn.control(
        "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
    SavedRefund refund = refunding.refundAll(paid, UUID.randomUUID()).refund();
    assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
    return refund;
  }

  private static void settle(SavedRefund refund, String status) {
    RazorpayStandIn.control("POST", "/_stub/refunds/" + refund.razorpayRefundId() + "/settle", Map.of("status", status));
  }

  private UUID refundMessageRow(Paid paid, String outcome) {
    var rows =
        messages.rowsOf(paid.razorpayPayment()).stream()
            .filter(row -> "refund.processed".equals(row.get("event")))
            .toList();
    assertThat(rows).singleElement().satisfies(row -> assertThat(row).containsEntry("outcome", outcome));
    return (UUID) rows.getFirst().get("id");
  }

  private static <T> List<T> atOnce(Callable<T> call) throws Exception {
    var together = new CyclicBarrier(10);
    var calls = new ArrayList<Callable<T>>();
    for (int i = 0; i < 10; i++) {
      calls.add(
          () -> {
            together.await();
            return call.call();
          });
    }
    try (var threads = Executors.newFixedThreadPool(10)) {
      var answers = new ArrayList<T>();
      for (Future<T> answer : threads.invokeAll(calls)) {
        answers.add(answer.get());
      }
      return answers;
    }
  }
}
