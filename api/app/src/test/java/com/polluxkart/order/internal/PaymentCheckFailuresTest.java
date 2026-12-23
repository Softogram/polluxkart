package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.Paying.assertPaid;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Paying.check;
import static com.polluxkart.order.internal.Paying.paid;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * When Razorpay fails while a payment is checked (#139): the order waits, the shopper gets a clean 503, and the same
 * report later confirms the order. The tests' settings give Razorpay 2 seconds to answer. The ids are those of the test
 * plan, docs/design/test/issue-139-verify-payment.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentCheckFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;

  private Paying paying;
  private Person shopper;
  private Placed order;
  private String razorpayOrder;
  private Report report;

  @BeforeEach
  void anOrderIsPaidAtRazorpay() {
    paying = new Paying(shop, people, port);
    shopper = people.shopper(port);
    order = paying.waiting(shopper);
    razorpayOrder = paying.begin(shopper, order);
    report = paid(razorpayOrder);
  }

  /** X7: whatever happened, no line of the log holds the key secret or the signature. */
  @AfterEach
  void theLogNeverHoldsASecret(CapturedOutput output) {
    RazorpayStandIn.answerAgain();
    Logs.assertNeverMention(output.getAll(), RazorpayStandIn.KEY_SECRET, report.signature());
  }

  /** X1: a late answer is not waited for a second time, and the payment is remembered. Later the report counts. */
  @Test
  void aLateAnswerLeavesTheOrderWaiting() {
    faults(Map.of("delay_ms", 3000, "times", 1));
    long started = System.nanoTime();

    Answer late = check(shopper, order, report);

    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    assertRefused(late, 503, "payment_check_unavailable");
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "AUTHORIZED")
        .containsEntry("razorpay_payment_id", report.payment());

    assertPaid(check(shopper, order, report));
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /** X2: a lost connection is tried again. Java's own client repeats a GET once, so two are lost here. */
  @Test
  void aLostConnectionIsTriedAgain() {
    faults(Map.of("drop", true, "times", 2));

    assertPaid(check(shopper, order, report));
  }

  /** X3: Razorpay that is busy for a moment is asked again. */
  @ParameterizedTest
  @ValueSource(ints = {429, 500, 502})
  void aBusyRazorpayIsAskedAgain(int status) {
    faults(Map.of("status", status, "times", 2));

    assertPaid(check(shopper, order, report));
  }

  /** X4: it is asked three times and no more. */
  @Test
  void aRazorpayThatStaysBusyIsAskedThreeTimes() {
    faults(Map.of("status", 503, "times", 3));

    assertRefused(check(shopper, order, report), 503, "payment_check_unavailable");
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);

    // The three failures are used up: a fourth request had met an answer.
    assertPaid(check(shopper, order, report));
  }

  /** X5: a payment that Razorpay does not know is asked for once, and is a line for whoever runs the shop. */
  @Test
  void aPaymentThatRazorpayDoesNotKnowIsAskedForOnce(CapturedOutput output) {
    String unknown = "pay_NobodyKnowsMe";
    Report signed = new Report(unknown + "0", RazorpayStandIn.signed(razorpayOrder, unknown + "0"));

    assertRefused(check(shopper, order, signed), 503, "payment_check_unavailable");

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(Logs.withEvent(output, "razorpay_refused"))
        .filteredOn(line -> line.path("status").asInt() == 400)
        .hasSize(1);
  }

  /** X6: while Razorpay takes its time, no connection of the shop waits inside a transaction. */
  @Test
  void noTransactionIsOpenWhileRazorpayIsAsked() throws Exception {
    faults(Map.of("delay_ms", 1500, "times", 1));
    var checking = CompletableFuture.supplyAsync(() -> check(shopper, order, report));
    for (int i = 0; i < 100 && !"AUTHORIZED".equals(paying.attemptOf(order, 1).get("status")); i++) {
      Thread.sleep(20);
    }
    Thread.sleep(300);

    assertThat(paying.attemptOf(order, 1)).as("Razorpay is still asked").containsEntry("status", "AUTHORIZED");
    List<String> waiting =
        database.queryForList(
            """
            SELECT state FROM pg_stat_activity
             WHERE usename = 'pk_app' AND datname = current_database() AND pid <> pg_backend_pid()
               AND state LIKE 'idle in transaction%'
            """,
            String.class);

    assertThat(waiting).isEmpty();
    assertPaid(checking.get());
  }

  private void faults(Map<String, ?> fault) {
    RazorpayStandIn.fault("GET", "/v1/payments/" + report.payment(), fault);
  }
}
