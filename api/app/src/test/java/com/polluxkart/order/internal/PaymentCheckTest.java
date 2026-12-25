package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static com.polluxkart.order.Checkout.withoutRequestId;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.Paying.assertPaid;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Paying.check;
import static com.polluxkart.order.internal.Paying.paid;
import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Facts;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.VerifyOutcome;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * Checking what Razorpay's window reports (#139), against the stand-in for Razorpay: only a payment that Razorpay
 * signed for this order, and took in full, confirms it, and only once. The ids are those of the test plan,
 * docs/design/test/issue-139-verify-payment.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentCheckTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private InventoryApi inventory;
  @Autowired private PaymentApi payments;
  @Autowired private PaidOrders paidOrders;

  private Paying paying;
  private Person shopper;

  @BeforeEach
  void aShopper() {
    paying = new Paying(shop, people, port);
    shopper = people.shopper(port);
  }

  @AfterEach
  void asANewShopHasIt() {
    RazorpayStandIn.answerAgain();
    Areas.asANewShopHasThem(database);
  }

  /** V1: an order placed through checkout and paid in the window is confirmed, with everything that follows. */
  @Test
  void aPaidOrderIsConfirmedWithEverythingThatFollows() {
    Store store = new Store(people.admin(port).browser(), database);
    String phone = store.phone("Galaxy A56").get(0);
    store.receive(phone, 5);
    // A pincode that no other test uses.
    directory.importDirectory(Areas.file("420000,LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    Browser browser = shopper.browser();
    add(browser, phone, 2);
    String home = address(browser, "UTTAR_PRADESH", "420000");
    String number =
        placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", totalOf(browser, home, "ONLINE")))
            .required("number")
            .asString();
    UUID order = idOf(database, number);
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    Answer started = pay(browser, number, UUID.randomUUID().toString());
    Report report = paid(JSON.readTree(started.body()).required("razorpayOrderId").asString());
    Instant before = Instant.now().minusSeconds(1);

    Answer answer = check(browser, number, report);

    assertPaid(answer);
    // At once, before any listener is awaited: the page opens the order next.
    assertThat(browser.get("/api/v1/orders/" + number).body())
        .contains("\"status\":\"CONFIRMED\"", "\"paymentStatus\":\"CAPTURED\"");
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    Map<String, Object> attempt = database.queryForMap("SELECT * FROM payment.payments WHERE order_id = ?", order);
    assertThat(attempt)
        .containsEntry("status", "CAPTURED")
        .containsEntry("razorpay_payment_id", report.payment())
        .containsEntry("mismatch", null);
    assertThat(((java.sql.Timestamp) attempt.get("captured_at")).toInstant()).isBetween(before, Instant.now());
  }

  /** V2: the same report again answers the same, asks Razorpay nothing, and changes nothing. */
  @Test
  void theSameReportAgainChangesNothing() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    assertPaid(check(shopper, order, report));
    Map<String, Object> attempt = paying.attemptOf(order, 1);
    failsWhenAsked(report);

    Answer again = check(shopper, order, report);

    assertPaid(again);
    assertThat(paying.attemptOf(order, 1)).isEqualTo(attempt);
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
  }

  /** V2: also once the order went on. It is paid, and nothing moves it back. */
  @Test
  void theSameReportAfterTheOrderWentOnChangesNothing() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    assertPaid(check(shopper, order, report));
    // From CONFIRMED on, as an order in cash begins.
    paying.walk.walked(order, OrderStatus.PACKED, true, ADMIN);
    Facts packed = paying.factsOf(order);

    assertPaid(check(shopper, order, report));

    assertThat(packed.status()).isEqualTo("PACKED");
    assertThat(paying.factsOf(order)).isEqualTo(packed);
  }

  /** V3: ten at the same moment confirm the order once, in five rounds. */
  @Test
  void tenReportsAtOnceConfirmOnce() throws Exception {
    for (int round = 1; round <= 5; round++) {
      Placed order = paying.waiting(shopper);
      Report report = paid(paying.begin(shopper, order));

      List<Answer> answers = tenTimesAtOnce(order, report);

      for (Answer answer : answers) {
        assertPaid(answer);
      }
      assertThat(paying.factsOf(order)).as("round %d", round).isEqualTo(CONFIRMED);
      assertThat(paying.capturesOf(order)).as("round %d", round).isEqualTo(1);
    }
  }

  /** V4: a report with one other digit, and one that somebody signed without the shop's key, change nothing. */
  @Test
  void aReportThatRazorpayDidNotSignChangesNothing(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report forged = paid(razorpayOrder, Map.of("outcome", "authorized", "signature", "wrong"));
    Report real = paid(razorpayOrder);
    char last = real.signature().charAt(63);
    Report changed = new Report(real.payment(), real.signature().substring(0, 63) + (last == 'a' ? 'b' : 'a'));
    failsWhenAsked(forged);
    failsWhenAsked(changed);

    for (Report wrong : List.of(forged, changed)) {
      assertRefused(check(shopper, order, wrong), 400, "payment_not_verified");
    }

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED").containsEntry("razorpay_payment_id", null);
    assertThat(Logs.withEvent(output, "payment_signature_refused"))
        .filteredOn(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .hasSize(2);
    Logs.assertNeverMention(output.getAll(), forged.signature(), changed.signature(), RazorpayStandIn.KEY_SECRET);
  }

  /**
   * V5, V6: a real payment of a cheaper order of the same shopper does not pay another one, also when the report names
   * the Razorpay order that it is really for.
   */
  @Test
  void aPaymentOfAnotherOrderPaysOnlyThatOne() {
    Placed other = paying.waiting(shopper);
    Placed order = paying.waiting(shopper);
    String othersRazorpayOrder = paying.begin(shopper, other);
    paying.begin(shopper, order);
    Report report = paid(othersRazorpayOrder);

    Answer without = check(shopper, order, report);
    Answer with =
        shopper
            .browser()
            .post(
                "/api/v1/orders/" + order.number() + "/payments/verify",
                Map.of(
                    "razorpayPaymentId", report.payment(),
                    "razorpaySignature", report.signature(),
                    "razorpayOrderId", othersRazorpayOrder));

    assertRefused(without, 400, "payment_not_verified");
    assertRefused(with, 400, "payment_not_verified");
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.factsOf(other)).isEqualTo(WAITING);
    assertPaid(check(shopper, other, report));
  }

  /** V7: another shopper's order answers exactly as a number that no order has, and stays as it is. */
  @Test
  void anotherShoppersOrderIsNotFound() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    Person stranger = people.shopper(port);
    failsWhenAsked(report);

    Answer theirs = check(stranger, order, report);
    Answer none = check(stranger.browser(), "PK2612-99999", report);

    assertRefused(theirs, 404, "order_not_found");
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
  }

  /** V8: a paisa less, a paisa more, or dollars: flagged once, and the order still waits. */
  @ParameterizedTest
  @CsvSource({"2999899,INR,AMOUNT", "2999901,INR,AMOUNT", "2999900,USD,CURRENCY"})
  void aPaymentOfAnotherAmountIsFlaggedAndConfirmsNothing(
      long paise, String currency, String wrong, CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report =
        paid(paying.begin(shopper, order), Map.of("outcome", "captured", "amount", paise, "currency", currency));

    Answer first = check(shopper, order, report);
    Answer again = check(shopper, order, report);

    assertRefused(first, 409, "payment_being_checked");
    assertRefused(again, 409, "payment_being_checked");
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.capturesOf(order)).isZero();
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "MISMATCHED")
        .containsEntry("razorpay_payment_id", report.payment())
        .containsEntry("captured_at", null)
        .containsEntry("mismatch", wrong)
        .containsEntry("mismatch_paise", paise)
        .containsEntry("mismatch_currency", currency);
    assertThat(linesOf(output, "payment_mismatch", order))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString(line.path("log").path("level").asString())).isEqualTo("ERROR");
              assertThat(line.path("mismatch").asString()).isEqualTo(wrong);
            });
  }

  /** V9: money that is only set aside is not paid yet. Once it is taken, the same report confirms the order. */
  @Test
  void anAuthorizedPaymentWaitsUntilItIsCaptured() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order), Map.of("outcome", "authorized"));

    Answer early = check(shopper, order, report);

    assertThat(early.status()).as(early.body()).isEqualTo(200);
    assertThat(early.body()).isEqualTo("{\"state\":\"WAITING\"}");
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "AUTHORIZED")
        .containsEntry("razorpay_payment_id", report.payment());

    RazorpayStandIn.settle(report.payment(), "captured");

    assertPaid(check(shopper, order, report));
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
  }

  /** V10: money that went back before the report came pays nothing. */
  @Test
  void aRefundedPaymentConfirmsNothing() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    assertThat(RazorpayStandIn.api("POST", "/v1/payments/" + report.payment() + "/refund", Map.of()).status())
        .isEqualTo(200);

    assertRefused(check(shopper, order, report), 409, "payment_being_checked");

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "MISMATCHED").containsEntry("mismatch", "REFUNDED");
  }

  /** V11: the report of the second attempt pays the second attempt. */
  @Test
  void theAttemptThatWasPaidIsFoundByItsSignature() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    Report report = paid(paying.begin(shopper, order));

    assertPaid(check(shopper, order, report));

    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CAPTURED");
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /** V12: two tabs paid. The order is confirmed by the first alone, and the second goes back in full (#144). */
  @Test
  void aSecondPaymentGoesBackAndConfirmsNothingMore(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String first = paying.begin(shopper, order);
    String second = paying.begin(shopper, order);
    Report one = paid(first);
    Report two = paid(second);

    assertPaid(check(shopper, order, one));
    assertRefused(check(shopper, order, two), 409, "payment_being_checked");

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CAPTURED");
    assertThat(paying.capturesOf(order)).isEqualTo(2);
    assertThat(linesOf(output, "captured_payment_without_order", order))
        .isNotEmpty()
        .allSatisfy(line -> assertThat(line.path("orderStatus").asString()).isEqualTo("CONFIRMED"));
    assertThat(refundsOf(order, 1)).isEmpty();
    assertThat(refundsOf(order, 2)).containsExactly(TOTAL + " PROCESSED PAID_TWICE");
  }

  /**
   * V13: an order that was cancelled meanwhile, other than by its time to pay running out, stays cancelled, and the
   * payment goes back in full (#144). This walk's cancel, unlike the shop's own, leaves the order's payment status as
   * it was.
   */
  @Test
  void aCancelledOrderStaysCancelledAndThePaymentGoesBack(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    paying.walk.walked(order, OrderStatus.CANCELLED, false, ADMIN);
    Facts cancelled = paying.factsOf(order);

    assertRefused(check(shopper, order, report), 409, "payment_being_checked");

    assertThat(paying.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.status()).isEqualTo("CANCELLED");
    assertThat(cancelled.payment()).isEqualTo("AWAITING");
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(linesOf(output, "captured_payment_without_order", order)).isNotEmpty();
    assertThat(refundsOf(order, 1)).containsExactly(TOTAL + " PROCESSED PAID_LATE");
  }

  /**
   * V14, V16: an order whose stock went back is not confirmed by the check, which says that its payment is being
   * checked; a moment later its stock is held again for the payment that came, and the order confirmed (#144). It is
   * not paid a second time either.
   */
  @Test
  void anOrderWithoutItsStockIsHeldAgainAfterTheCheck(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    inventory.release(
        new ReservationId(
            database.queryForObject(
                "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order.id().value())));
    Facts released = paying.factsOf(order);

    assertRefused(check(shopper, order, report), 409, "payment_being_checked");

    assertThat(released.stock()).isEqualTo("RELEASED");
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(linesOf(output, "captured_payment_without_order", order)).isNotEmpty();
    assertThat(refundsOf(order, 1)).isEmpty();
    assertRefused(
        pay(shopper.browser(), order.number(), UUID.randomUUID().toString()), 409, "order_not_awaiting_payment");
    assertThat(paying.attemptsOf(order)).isEqualTo(1);
  }

  /** V15: without a session, a body, or the forms of Razorpay's ids and signatures, nobody is asked anything. */
  @Test
  void whatIsNoReportIsRefusedBeforeAnyWork() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));
    failsWhenAsked(report);
    String path = "/api/v1/orders/" + order.number() + "/payments/verify";

    assertRefused(check(new Browser(port), order.number(), report), 401, "unauthenticated");
    Answer empty = shopper.browser().post(path, Map.of());
    assertRefused(empty, 400, "validation_failed");
    assertThat(empty.body()).contains("\"field\":\"razorpayPaymentId\"", "\"field\":\"razorpaySignature\"");
    for (String id :
        List.of("", "pay_", "order_IH4NVgf4Dreq1l", "pay_../orders/x12", report.payment() + "x", report.payment() + "\n")) {
      Answer answer = check(shopper, order, new Report(id, report.signature()));
      assertRefused(answer, 400, "validation_failed");
      assertThat(answer.body()).contains("\"field\":\"razorpayPaymentId\"").doesNotContain("razorpaySignature");
    }
    for (String signature : List.of("", "0d4e", report.signature() + "0", "A" + report.signature().substring(1))) {
      Answer answer = check(shopper, order, new Report(report.payment(), signature));
      assertRefused(answer, 400, "validation_failed");
      assertThat(answer.body()).contains("\"field\":\"razorpaySignature\"").doesNotContain("razorpayPaymentId");
    }
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
  }

  /** V16: while money for the order is with Razorpay, nobody is asked to pay again, with an old key or a new one. */
  @ParameterizedTest
  @CsvSource({"authorized,2999900,AUTHORIZED", "captured,2999899,MISMATCHED"})
  void noSecondPaymentStartsWhileOneIsChecked(String outcome, long paise, String status) {
    Placed order = paying.waiting(shopper);
    String key = UUID.randomUUID().toString();
    String razorpayOrder =
        JSON.readTree(pay(shopper.browser(), order.number(), key).body()).required("razorpayOrderId").asString();
    check(shopper, order, paid(razorpayOrder, Map.of("outcome", outcome, "amount", paise)));
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", status);

    assertRefused(pay(shopper.browser(), order.number(), key), 409, "payment_being_checked");
    assertRefused(
        pay(shopper.browser(), order.number(), UUID.randomUUID().toString()), 409, "payment_being_checked");

    assertThat(paying.attemptsOf(order)).isEqualTo(1);
  }

  /**
   * V17: payment took the money into account, and the request died before the order heard of it. The event confirms the
   * order. Payment is asked here as order asks it, and order's own part is left out.
   */
  @Test
  void theEventConfirmsTheOrderWhenTheRequestDied() {
    Placed order = paying.waiting(shopper);
    Report report = paid(paying.begin(shopper, order));

    var said = payments.verify(new VerifyPayment(order.id(), report.payment(), report.signature()));

    assertThat(said.outcome()).isEqualTo(VerifyOutcome.CAPTURED);
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
  }

  /** V18: the right payment, after a wrong one of the same attempt, counts, and the mismatch stays on the record. */
  @Test
  void theRightPaymentAfterAMismatchCounts() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report wrong = paid(razorpayOrder, Map.of("outcome", "authorized", "amount", TOTAL - 1));
    assertRefused(check(shopper, order, wrong), 409, "payment_being_checked");
    Report right = paid(razorpayOrder);

    assertPaid(check(shopper, order, right));

    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "CAPTURED")
        .containsEntry("razorpay_payment_id", right.payment())
        .containsEntry("mismatch", "AMOUNT")
        .containsEntry("mismatch_paise", TOTAL - 1);
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(order)).isEqualTo(1);
  }

  /** V19: order looks at the amount itself, whatever payment announces. */
  @Test
  void moneyOfAnotherAmountNeverConfirmsAnOrder(CapturedOutput output) {
    Placed order = paying.waiting(shopper);

    boolean confirmed =
        paidOrders.confirm(
            new PaymentCaptured(order.id(), UUID.randomUUID(), new Money(TOTAL - 1), Instant.now()));

    assertThat(confirmed).isFalse();
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(linesOf(output, "captured_payment_without_order", order)).hasSize(1);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The refunds of the order's attempt with this number (#144, #145): amount, status and reason, oldest first. */
  private List<String> refundsOf(Placed order, int attempt) {
    paying.awaitListeners();
    return database.queryForList(
        "SELECT amount_paise || ' ' || status || ' ' || reason FROM payment.refunds WHERE payment_id = ?"
            + " ORDER BY requested_at, id",
        String.class,
        paying.attemptOf(order, attempt).get("id"));
  }

  /** From now on Razorpay fails when it is asked about this payment, so an answer without a failure did not ask. */
  private static void failsWhenAsked(Report report) {
    RazorpayStandIn.fault("GET", "/v1/payments/" + report.payment(), Map.of("status", 500, "times", 50));
  }

  private static List<JsonNode> linesOf(CapturedOutput output, String event, Placed order) {
    return Logs.withEvent(output, event).stream()
        .filter(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .toList();
  }

  private List<Answer> tenTimesAtOnce(Placed order, Report report) throws Exception {
    var gate = new CountDownLatch(1);
    var answers = new ArrayList<Answer>();
    try (var threads = Executors.newFixedThreadPool(10)) {
      var running = new ArrayList<Future<Answer>>();
      for (int i = 0; i < 10; i++) {
        running.add(
            threads.submit(
                () -> {
                  gate.await();
                  return check(shopper, order, report);
                }));
      }
      gate.countDown();
      for (Future<Answer> one : running) {
        answers.add(one.get());
      }
    }
    return answers;
  }
}
