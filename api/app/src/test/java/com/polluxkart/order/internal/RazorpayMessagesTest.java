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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Razorpay's messages to the shop (#140), against the stand-in for Razorpay: a message that Razorpay signed confirms
 * its order exactly as the page's report does, once, whichever comes first and however often; anything else changes
 * nothing. The ids are those of the test plan, docs/design/test/issue-140-razorpay-webhooks.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RazorpayMessagesTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;

  private Paying paying;
  private Messages messages;
  private Person shopper;

  @BeforeEach
  void aShopper() {
    paying = new Paying(shop, people, port);
    messages = new Messages(port, database);
    shopper = people.shopper(port);
  }

  /** M18: whatever a test did, no line of the log holds a secret, a signature, a message or what the shopper gave. */
  @AfterEach
  void theLogNeverHoldsAMessage(CapturedOutput output) {
    RazorpayStandIn.answerAgain();
    var never = new ArrayList<>(List.of(RazorpayStandIn.WEBHOOK_SECRET, RazorpayStandIn.KEY_SECRET));
    for (Message message : messages.posted()) {
      never.add(message.body());
      never.addAll(message.personal());
      if (message.signature() != null && !message.signature().isBlank()) {
        never.add(message.signature());
      }
    }
    Logs.assertNeverMention(output.getAll(), never.toArray(String[]::new));
  }

  /**
   * M1: the shopper pays and closes the browser, so no report comes. Razorpay's messages alone confirm the order, with
   * everything that follows.
   */
  @Test
  void theMessagesAloneConfirmTheOrder() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    List<Message> sent = Messages.of(report.payment());
    assertThat(sent).extracting(Message::event).containsExactly("payment.authorized", "payment.captured", "order.paid");

    for (Message message : sent) {
      Answer answer = messages.post(message);

      assertThat(answer.status()).as(answer.body()).isEqualTo(200);
      assertThat(answer.body()).isEmpty();
    }

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "CAPTURED")
        .containsEntry("razorpay_payment_id", report.payment())
        .containsEntry("mismatch", null);
    List<Map<String, Object>> rows = messages.rowsOf(report.payment());
    assertThat(rows).hasSize(3);
    for (int at = 0; at < 3; at++) {
      Message message = sent.get(at);
      assertThat(rows.get(at))
          .containsEntry("razorpay_event_id", message.id())
          .containsEntry("event", message.event())
          .containsEntry("outcome", "SETTLED")
          .containsEntry("razorpay_order_id", paying.attemptOf(order, 1).get("razorpay_order_id"));
      assertThat((byte[]) rows.get(at).get("body")).as("the exact bytes").isEqualTo(message.bytes());
      assertThat(rows.get(at).get("handled_at")).isNotNull();
    }
  }

  /** M2: one message ten times at the same moment confirms its order once, in five rounds. */
  @Test
  void tenCopiesAtOnceConfirmOnce() throws Exception {
    for (int round = 1; round <= 5; round++) {
      Placed order = paying.waiting(shopper);
      Report report = paid(paying.begin(shopper, order));
      Message captured = Messages.of(report.payment(), "payment.captured");

      List<Answer> answers = atOnce(10, () -> messages.post(captured));

      assertThat(answers).extracting(Answer::status).as("round %d", round).containsOnly(200);
      assertThat(messages.rowsOf(report.payment())).as("round %d", round).hasSize(1);
      assertThat(paying.factsOf(order)).as("round %d", round).isEqualTo(CONFIRMED);
      assertThat(paying.capturesOf(order)).as("round %d", round).isEqualTo(1);
    }
  }

  /**
   * M3 and M4: the messages before the page's report, or after it, end the same. The report after the messages asks
   * Razorpay nothing.
   */
  @Test
  void theMessagesAndTheReportEndTheSameInEitherOrder() {
    Placed first = paying.waiting(shopper);
    Report firstReport = paid(paying.begin(shopper, first));
    Messages.of(firstReport.payment()).forEach(this::posted);
    paying.awaitListeners();
    failsWhenAsked(firstReport);

    assertPaid(check(shopper, first, firstReport));

    Placed second = paying.waiting(shopper);
    Report secondReport = paid(paying.begin(shopper, second));
    assertPaid(check(shopper, second, secondReport));
    Messages.of(secondReport.payment()).forEach(this::posted);

    for (Placed order : List.of(first, second)) {
      assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
      assertThat(paying.capturesOf(order)).isEqualTo(1);
      assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED").containsEntry("mismatch", null);
    }
    for (Report report : List.of(firstReport, secondReport)) {
      assertThat(messages.rowsOf(report.payment())).extracting(row -> row.get("outcome")).containsOnly("SETTLED");
    }
  }

  /** M5: the report and the three messages at the same moment confirm the order once, in five rounds. */
  @Test
  void theReportAndTheMessagesAtOnceConfirmOnce() throws Exception {
    for (int round = 1; round <= 5; round++) {
      Placed order = paying.waiting(shopper);
      Report report = paid(paying.begin(shopper, order));
      List<Message> sent = Messages.of(report.payment());
      var gate = new CountDownLatch(1);
      var answers = new ArrayList<Answer>();
      try (var threads = Executors.newFixedThreadPool(4)) {
        var running = new ArrayList<Future<Answer>>();
        running.add(threads.submit(() -> after(gate, () -> check(shopper, order, report))));
        for (Message message : sent) {
          running.add(threads.submit(() -> after(gate, () -> messages.post(message))));
        }
        gate.countDown();
        for (Future<Answer> one : running) {
          answers.add(one.get());
        }
      }

      assertThat(answers).extracting(Answer::status).as("round %d", round).containsOnly(200);
      assertThat(paying.factsOf(order)).as("round %d", round).isEqualTo(CONFIRMED);
      assertThat(paying.capturesOf(order)).as("round %d", round).isEqualTo(1);
    }
  }

  /**
   * M6 and M7: a signature that does not fit these exact bytes with the webhook secret is refused, nothing of the
   * message is kept, and the log says it without a word of the message.
   */
  @Test
  void aMessageThatRazorpayDidNotSignChangesNothing(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    Message captured = Messages.of(report.payment(), "payment.captured");
    String signature = captured.signature();
    char other = signature.charAt(10) == 'a' ? 'b' : 'a';
    byte[] oneByteOff = captured.bytes();
    oneByteOff[oneByteOff.length / 2] ^= 0x01;
    List<Message> forged =
        List.of(
            captured.withSignature(signature.substring(0, 10) + other + signature.substring(11)),
            captured.withSignature(RazorpayStandIn.signedWith(RazorpayStandIn.KEY_SECRET, captured.bytes())),
            captured.withSignature(RazorpayStandIn.signedWith("not-the-webhook-secret!", captured.bytes())),
            captured.withSignature(signature.toUpperCase(Locale.ROOT)),
            captured.withSignature(""),
            captured.withSignature(null),
            captured.withBody(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(JSON.readTree(captured.body()))),
            captured.withBody(captured.body() + " "),
            captured.withBody(new String(oneByteOff, StandardCharsets.UTF_8)));

    for (Message message : forged) {
      Answer answer = messages.post(message);

      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("webhook_signature_invalid");
      assertThat(messages.rowsWith(message)).isEmpty();
    }

    assertThat(messages.rowsOf(report.payment())).isEmpty();
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    List<JsonNode> lines = Logs.withEvent(output, "webhook_signature_failed");
    assertThat(lines).hasSize(forged.size());
    assertThat(lines).allSatisfy(line -> assertThat(levelOf(line)).isEqualTo("WARN"));
    assertThat(lines).filteredOn(line -> !line.path("signed").asBoolean()).hasSize(1);
    Logs.assertNeverMention(output.getAll(), captured.id(), report.payment(), captured.body());
  }

  /** M8: a payment of another amount or currency is flagged once, and its order still waits. */
  @ParameterizedTest
  @CsvSource({"2999899,INR,AMOUNT", "2999900,USD,CURRENCY"})
  void aPaymentOfAnotherAmountIsFlaggedOnce(long paise, String currency, String wrong, CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report =
        paid(paying.begin(shopper, order), Map.of("outcome", "captured", "amount", paise, "currency", currency));
    Message captured = Messages.of(report.payment(), "payment.captured");

    posted(captured);
    paying.awaitListeners();
    posted(captured);
    posted(Messages.of(report.payment(), "order.paid"));

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.capturesOf(order)).isZero();
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "MISMATCHED")
        .containsEntry("razorpay_payment_id", report.payment())
        .containsEntry("mismatch", wrong)
        .containsEntry("mismatch_paise", paise)
        .containsEntry("mismatch_currency", currency);
    assertThat(linesOf(output, "payment_mismatch", order)).hasSize(1);
    assertThat(messages.rowsOf(report.payment())).extracting(row -> row.get("outcome")).containsOnly("SETTLED");
  }

  /** M9: money that is only set aside keeps the order waiting. Once it is taken, its message confirms the order. */
  @Test
  void anAuthorizedPaymentWaitsUntilItIsCaptured() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order), Map.of("outcome", "authorized"));

    posted(Messages.of(report.payment(), "payment.authorized"));

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "AUTHORIZED")
        .containsEntry("razorpay_payment_id", report.payment());
    assertThat(messages.rowsOf(report.payment())).singleElement().satisfies(row -> outcome(row, "SETTLED"));

    RazorpayStandIn.settle(report.payment(), "captured");
    posted(Messages.of(report.payment(), "payment.captured"));

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
  }

  /** M10: a declined payment changes nothing, and a second one in the same window confirms the order. */
  @Test
  void aFailedPaymentLeavesTheWindowOpen() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    JsonNode declined = RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "failed"));
    String failedPayment = declined.required("payment").required("id").asString();

    posted(Messages.of(failedPayment, "payment.failed"));

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "CREATED")
        .containsEntry("razorpay_payment_id", null);
    assertThat(messages.rowsOf(failedPayment)).singleElement().satisfies(row -> outcome(row, "SETTLED"));

    Report second = paid(razorpayOrder);
    Messages.of(second.payment()).forEach(this::posted);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("razorpay_payment_id", second.payment());
  }

  /** M11: a refund's message and one about money that Razorpay paid out are kept, and change nothing. */
  @Test
  void anotherEventIsKeptAndChangesNothing() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    Messages.of(report.payment()).forEach(this::posted);
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    RazorpayStandIn.Answer refund =
        RazorpayStandIn.api(
            "POST", "/v1/payments/" + report.payment() + "/refund", Map.of("amount", Paying.TOTAL));
    assertThat(refund.status()).as(refund.text()).isEqualTo(200);
    Message processed = Messages.of(report.payment(), "refund.processed");
    Message settlement =
        Messages.signed(
            "settlement.processed",
            "{\"entity\":\"event\",\"event\":\"settlement.processed\",\"contains\":[\"settlement\"],\"payload\":"
                + "{\"settlement\":{\"entity\":{\"id\":\"setl_"
                + UUID.randomUUID().toString().substring(0, 14)
                + "\",\"amount\":2939902,\"status\":\"processed\"}}},\"created_at\":1767000000}");

    posted(processed);
    posted(settlement);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    for (Message message : List.of(processed, settlement)) {
      assertThat(messages.rowsWith(message))
          .singleElement()
          .satisfies(row -> outcome(row, "KEPT"))
          .satisfies(row -> assertThat(row).containsEntry("event", message.event()));
    }
  }

  /** M12: a payment of a Razorpay order that the shop never made changes no attempt. */
  @Test
  void aPaymentThatTheShopNeverAskedForChangesNothing(CapturedOutput output) {
    String elsewhere = RazorpayStandIn.order(Paying.TOTAL).required("id").asString();
    Report report = paid(elsewhere);

    Messages.of(report.payment()).forEach(this::posted);
    paying.awaitListeners();

    assertThat(messages.rowsOf(report.payment()))
        .hasSize(3)
        .allSatisfy(row -> outcome(row, "NOT_OURS"));
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM payment.payments WHERE razorpay_order_id = ? OR razorpay_payment_id = ?",
                Integer.class,
                elsewhere,
                report.payment()))
        .isZero();
    List<String> rows =
        messages.rowsOf(report.payment()).stream().map(row -> row.get("id").toString()).toList();
    assertThat(Logs.withEvent(output, "razorpay_event_not_ours"))
        .filteredOn(line -> rows.contains(line.path("paymentEvent").asString()))
        .hasSize(3);
  }

  /**
   * M13: a message that tells of an earlier moment changes nothing: payment.authorized after the capture, and the
   * capture of a first payment after a second one paid the order, which a person is told of.
   */
  @Test
  void aMessageOfAnEarlierMomentChangesNothing(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report first = paid(razorpayOrder, Map.of("outcome", "authorized"));
    Report second = paid(razorpayOrder);

    posted(Messages.of(second.payment(), "payment.captured"));
    posted(Messages.of(second.payment(), "payment.authorized"));
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    RazorpayStandIn.settle(first.payment(), "captured");
    posted(Messages.of(first.payment(), "payment.captured"));
    posted(Messages.of(first.payment(), "payment.authorized"));

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
    assertThat(paying.attemptOf(order, 1)).containsEntry("razorpay_payment_id", second.payment());
    assertThat(linesOf(output, "payment_captured_twice", order)).isNotEmpty();
  }

  /** M14: a message without its event id is kept once under the hash of its bytes, and a person is told. */
  @Test
  void aMessageWithoutItsIdIsKeptOnce(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    Message captured = Messages.of(report.payment(), "payment.captured");

    posted(captured.withId(null));
    posted(captured);
    posted(captured.withId("evt_not-of-razorpay"));

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(messages.rowsWith(captured))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("razorpay_event_id", null))
        .satisfies(row -> outcome(row, "SETTLED"));
    assertThat(Logs.withEvent(output, "webhook_unexpected"))
        .singleElement()
        .satisfies(line -> assertThat(levelOf(line)).isEqualTo("ERROR"))
        .satisfies(line -> assertThat(line.path("readable").asBoolean()).isTrue());
  }

  /** M15: a signed message that is no JSON is kept once, answered with 200, and a person is told. */
  @Test
  void aSignedMessageThatIsNoJsonIsKeptOnce(CapturedOutput output) {
    Message strange = Messages.signed("unknown", "<html>not json " + UUID.randomUUID() + "</html>");

    posted(strange);
    posted(strange);

    assertThat(messages.rowsWith(strange))
        .singleElement()
        .satisfies(row -> outcome(row, "UNREADABLE"))
        .satisfies(row -> assertThat(row).containsEntry("event", null).containsEntry("razorpay_event_id", strange.id()));
    assertThat(Logs.withEvent(output, "webhook_unexpected"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("readable").asBoolean()).isFalse());
  }

  /** M16: the same bytes under another event id are the same message. */
  @Test
  void theSameBytesUnderAnotherIdAreKeptOnce() {
    Message message =
        Messages.signed(
            "settlement.processed",
            "{\"entity\":\"event\",\"event\":\"settlement.processed\",\"contains\":[],\"payload\":{},\"created_at\":"
                + System.nanoTime()
                + "}");

    posted(message);
    posted(message.withId(Messages.newEventId()));

    assertThat(messages.rowsWith(message))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("razorpay_event_id", message.id()));
  }

  /** M17: no session, no CSRF token and no cookie: Razorpay's servers have none, and the door needs none. */
  @Test
  void theDoorNeedsNothingButTheSignature() {
    Message message =
        Messages.signed(
            "settlement.processed",
            "{\"entity\":\"event\",\"event\":\"settlement.processed\",\"payload\":{},\"created_at\":" + System.nanoTime() + "}");

    Answer answer = messages.send(message.bytes(), Map.of("X-Razorpay-Signature", message.signature()));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(messages.rowsWith(message)).singleElement().satisfies(row -> outcome(row, "KEPT"));
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** Posts a message, which Razorpay must find answered with 200 and no body. */
  private void posted(Message message) {
    Answer answer = messages.post(message);
    assertThat(answer.status()).as(message.event() + ": " + answer.body()).isEqualTo(200);
    assertThat(answer.body()).isEmpty();
  }

  private static void outcome(Map<String, Object> row, String outcome) {
    assertThat(row).containsEntry("outcome", outcome);
  }

  /** From now on Razorpay fails when it is asked about this payment, so an answer without a failure did not ask. */
  private static void failsWhenAsked(Report report) {
    RazorpayStandIn.fault("GET", "/v1/payments/" + report.payment(), Map.of("status", 500, "times", 50));
  }

  private static String levelOf(JsonNode line) {
    return line.path("level").asString(line.path("log").path("level").asString());
  }

  private static List<JsonNode> linesOf(CapturedOutput output, String event, Placed order) {
    return Logs.withEvent(output, event).stream()
        .filter(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .toList();
  }

  private static Answer after(CountDownLatch gate, Callable<Answer> then) throws Exception {
    gate.await();
    return then.call();
  }

  private static List<Answer> atOnce(int times, Callable<Answer> one) throws Exception {
    var gate = new CountDownLatch(1);
    var answers = new ArrayList<Answer>();
    try (var threads = Executors.newFixedThreadPool(times)) {
      var running = new ArrayList<Future<Answer>>();
      for (int i = 0; i < times; i++) {
        running.add(threads.submit(() -> after(gate, one)));
      }
      gate.countDown();
      for (Future<Answer> each : running) {
        answers.add(each.get());
      }
    }
    return answers;
  }
}
