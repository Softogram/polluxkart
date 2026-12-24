package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.Paying.assertPaid;
import static com.polluxkart.order.internal.Paying.check;
import static com.polluxkart.order.internal.Paying.paid;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Messages.Message;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.RazorpayEventKept;
import java.time.Duration;
import java.util.ArrayList;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Razorpay's messages when Razorpay itself does not answer, or the listener runs twice (#140): Razorpay gets its
 * answer at once whatever happens, the message waits, and the order is confirmed once when Razorpay answers again. The
 * ids are those of the test plan, docs/design/test/issue-140-razorpay-webhooks.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RazorpayMessageFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;
  @Autowired private FailedEventPublications failed;
  @Autowired private ApplicationEventPublisher publisher;
  @Autowired private PlatformTransactionManager transactions;

  private Paying paying;
  private Messages messages;
  private Person shopper;
  private Placed order;
  private Report report;
  private Message captured;

  @BeforeEach
  void anOrderIsPaidAtRazorpay() {
    paying = new Paying(shop, people, port);
    messages = new Messages(port, database);
    shopper = people.shopper(port);
    order = paying.waiting(shopper);
    report = paid(paying.begin(shopper, order));
    captured = Messages.of(report.payment(), "payment.captured");
  }

  /** M18 here too: whatever happened, no line of the log holds a secret, a signature or the message. */
  @AfterEach
  void theLogNeverHoldsAMessage(CapturedOutput output) {
    RazorpayStandIn.answerAgain();
    Logs.assertNeverMention(
        output.getAll(),
        RazorpayStandIn.WEBHOOK_SECRET,
        RazorpayStandIn.KEY_SECRET,
        captured.signature(),
        captured.body(),
        report.signature());
  }

  /**
   * X1: Razorpay answers 503 to every question about the payment. Razorpay's message still gets its 200 at once, the
   * message waits, and once Razorpay answers again, the listener handed it once more confirms the order.
   */
  @Test
  void aMessageWaitsWhileRazorpayDoesNotAnswer(CapturedOutput output) {
    faults(Map.of("status", 503, "times", 50));
    long started = System.nanoTime();

    Answer answer = messages.post(captured);

    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    UUID row = onlyRow(null);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "AUTHORIZED")
        .containsEntry("razorpay_payment_id", report.payment());
    assertThat(linesOf(output, "payment_not_checked"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("failure").asString()).isEqualTo("BUSY"));

    RazorpayStandIn.answerAgain();
    // The library reads the oldest failed events first, 100 by default, and filters only those. The other tests
    // leave more than 100 in the database that they share, and then this one was never read (full check of #140).
    List<UUID> others = olderFailedEvents(101);
    try {
      failed.resubmit(
          ResubmissionOptions.defaults()
              .withBatchSize(Integer.MAX_VALUE)
              .withFilter(
                  publication -> publication.getEvent() instanceof RazorpayEventKept kept && kept.event().equals(row)));

      assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
      assertThat(paying.capturesOf(order)).isEqualTo(1);
      onlyRow("SETTLED");
    } finally {
      others.forEach(id -> database.update("DELETE FROM platform.event_publication WHERE id = ?", id));
    }
  }

  /** X2: an attempt that this payment captured already needs no question to Razorpay. */
  @Test
  void aPaymentThatIsCapturedAlreadyAsksNothing(CapturedOutput output) {
    assertPaid(check(shopper, order, report));
    faults(Map.of("status", 500, "times", 50));

    assertThat(messages.post(captured).status()).isEqualTo(200);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    onlyRow("SETTLED");
    assertThat(linesOf(output, "payment_not_checked")).isEmpty();
  }

  /** X3: the listener handed one message twice at the same moment confirms the order once. */
  @Test
  void twoRunsForOneMessageConfirmOnce() {
    UUID row = waitingRow();

    handTwiceAtOnce(row);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
    onlyRow("SETTLED");
  }

  /**
   * X3: a run that broke off after the capture, before it wrote what became of the message, is done again without a
   * question to Razorpay and without a second capture.
   */
  @Test
  void aRunThatBrokeOffAfterTheCaptureIsDoneAgainWithoutHarm(CapturedOutput output) {
    UUID row = waitingRow();
    // As the run that broke off left it: the attempt captured by this payment, the message without its outcome.
    assertPaid(check(shopper, order, report));
    faults(Map.of("status", 500, "times", 50));

    handTwiceAtOnce(row);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
    onlyRow("SETTLED");
  }

  /** X4: while the listener waits for Razorpay, no connection of the shop waits inside a transaction. */
  @Test
  void noTransactionIsOpenWhileRazorpayIsAsked() throws Exception {
    faults(Map.of("delay_ms", 1500, "times", 1));

    assertThat(messages.post(captured).status()).isEqualTo(200);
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
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The message kept and its run failed, because Razorpay did not answer. Razorpay answers again afterwards. */
  private UUID waitingRow() {
    faults(Map.of("status", 503, "times", 50));
    assertThat(messages.post(captured).status()).isEqualTo(200);
    paying.awaitListeners();
    UUID row = onlyRow(null);
    RazorpayStandIn.answerAgain();
    return row;
  }

  /** As the job EventRetry and a second copy of the event would: two runs of the listener at the same moment. */
  private void handTwiceAtOnce(UUID row) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              publisher.publishEvent(new RazorpayEventKept(row));
              publisher.publishEvent(new RazorpayEventKept(row));
            });
    // Both runs start after the commit, each in a thread of its own.
    paying.awaitListeners();
  }

  /** The one row of the payment, with this outcome; null for none yet. */
  private UUID onlyRow(String outcome) {
    List<Map<String, Object>> rows = messages.rowsOf(report.payment());
    assertThat(rows).singleElement().satisfies(row -> assertThat(row).containsEntry("outcome", outcome));
    return (UUID) rows.getFirst().get("id");
  }

  /** Failed runs of the listener for messages that are not this test's, older than any of the tests' events. */
  private List<UUID> olderFailedEvents(int count) {
    List<UUID> ids = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      UUID id = UUID.randomUUID();
      database.update(
          """
          INSERT INTO platform.event_publication
                 (id, listener_id, event_type, serialized_event, publication_date, status, completion_attempts,
                  last_resubmission_date)
          VALUES (?, 'payment.settle_razorpay_event', ?, ?, '2000-01-01T00:00:00Z', 'FAILED', 1, '2000-01-01T00:00:00Z')
          """,
          id,
          RazorpayEventKept.class.getName(),
          "{\"event\":\"" + UUID.randomUUID() + "\"}");
      ids.add(id);
    }
    return ids;
  }

  private void faults(Map<String, ?> fault) {
    RazorpayStandIn.fault("GET", "/v1/payments/" + report.payment(), fault);
  }

  private List<JsonNode> linesOf(CapturedOutput output, String event) {
    return Logs.withEvent(output, event).stream()
        .filter(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .toList();
  }
}
