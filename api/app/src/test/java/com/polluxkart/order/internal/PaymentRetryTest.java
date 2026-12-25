package com.polluxkart.order.internal;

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
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.UserId;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Trying again to pay an order (#141), against the stand-in for Razorpay: each "Pay now" is a new attempt with its
 * own Razorpay order, earlier attempts stay as they were, the order is confirmed once whichever of them is paid, and a
 * refusal asks Razorpay nothing. The ids are those of docs/design/test/issue-141-retry-payment.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentRetryTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;

  private Paying paying;
  private Person shopper;

  @BeforeEach
  void aShopper() {
    paying = new Paying(shop, people, port);
    shopper = people.shopper(port);
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  /** T1: after a dismissed attempt, "Pay now" starts attempt 2 with its own Razorpay order, and attempt 1 stays. */
  @Test
  void aDismissedAttemptStaysAndTheNextHasItsOwnRazorpayOrder() {
    Placed order = paying.waiting(shopper);
    String dismissed = paying.begin(shopper, order);
    Map<String, Object> first = paying.attemptOf(order, 1);

    JsonNode next = started(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));

    assertThat(next.required("attempt").asInt()).isEqualTo(2);
    String second = next.required("razorpayOrderId").asString();
    assertThat(second).isNotEqualTo(dismissed);
    assertThat(next.required("amountPaise").asLong()).isEqualTo(TOTAL);
    assertThat(paying.attemptOf(order, 1)).isEqualTo(first);
    assertThat(paying.attemptOf(order, 2))
        .containsEntry("status", "CREATED")
        .containsEntry("razorpay_order_id", second)
        .containsEntry("amount_paise", TOTAL);
    JsonNode atRazorpay = RazorpayStandIn.api("GET", "/v1/orders/" + dismissed, null).json();
    assertThat(atRazorpay.required("status").asString()).isEqualTo("created");
    assertThat(atRazorpay.required("amount_paid").asLong()).isZero();
    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
  }

  /** T2: after an attempt that Razorpay did not create, a new key starts attempt 2, and attempt 1 stays closed. */
  @Test
  void anAttemptThatRazorpayDidNotCreateIsFollowedByTheNext() {
    Placed order = paying.waiting(shopper);
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));

    assertRefused(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()), 503, "payment_unavailable");
    Map<String, Object> failed = paying.attemptOf(order, 1);
    JsonNode next = started(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));

    assertThat(failed).containsEntry("status", "NOT_CREATED").containsEntry("failure", "BUSY");
    assertThat(next.required("attempt").asInt()).isEqualTo(2);
    assertThat(paying.attemptOf(order, 1)).isEqualTo(failed);
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CREATED");
  }

  /**
   * T3, T4: attempt 2 is paid and confirms the order once. Then the window of attempt 1, left open in another tab, is
   * paid too: that money goes back in full (#144), and the order stays exactly as attempt 2 left it.
   */
  @Test
  void theRetryConfirmsOnceAndALaterPaymentOfTheFirstConfirmsNothingMore(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String dismissed = paying.begin(shopper, order);
    String retried = paying.begin(shopper, order);

    assertPaid(check(shopper, order, paid(retried)));

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CAPTURED");

    assertRefused(check(shopper, order, paid(dismissed)), 409, "payment_being_checked");

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(Logs.withEvent(output, "captured_payment_without_order"))
        .filteredOn(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .isNotEmpty()
        .allSatisfy(line -> assertThat(line.path("orderStatus").asString()).isEqualTo("CONFIRMED"));
    assertThat(
            database.queryForList(
                "SELECT amount_paise || ' ' || reason FROM payment.refunds WHERE payment_id = ?",
                String.class,
                paying.attemptOf(order, 1).get("id")))
        .containsExactly(Paying.TOTAL + " PAID_TWICE");
  }

  /**
   * T5: two tabs press "Pay now" at the same moment after a dismissed attempt, and both pay at the same moment: two
   * attempts with their own numbers and Razorpay orders, and one confirmation. Five rounds, each with a new order.
   */
  @Test
  void twoTabsAtOnceStartTwoAttemptsAndConfirmTheOrderOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = paying.waiting(shopper);
      paying.begin(shopper, order);
      Browser tab = shopper.browser();

      List<Answer> starts =
          Browser.atOnce(
              () -> pay(tab, order.number(), UUID.randomUUID().toString()),
              () -> pay(tab, order.number(), UUID.randomUUID().toString()));

      List<JsonNode> both = starts.stream().map(PaymentRetryTest::started).toList();
      assertThat(both).extracting(one -> one.required("attempt").asInt()).containsExactlyInAnyOrder(2, 3);
      String one = both.get(0).required("razorpayOrderId").asString();
      String other = both.get(1).required("razorpayOrderId").asString();
      assertThat(one).isNotEqualTo(other);
      Report first = paid(one);
      Report second = paid(other);

      List<Answer> checks = Browser.atOnce(() -> check(tab, order.number(), first), () -> check(tab, order.number(), second));

      assertThat(checks).extracting(Answer::status).as("round %d", round).containsExactlyInAnyOrder(200, 409);
      assertThat(checks).filteredOn(answer -> answer.status() == 409).extracting(Answer::code)
          .containsExactly("payment_being_checked");
      assertThat(paying.factsOf(order)).as("round %d", round).isEqualTo(CONFIRMED);
      assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CAPTURED");
      assertThat(paying.attemptOf(order, 3)).containsEntry("status", "CAPTURED");
      assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    }
  }

  /** T6: the key of attempt 2 twice at the same moment, and once more later, is one attempt 2. */
  @Test
  void oneKeyOfTheRetryTwiceAtOnceIsOneAttempt() throws Exception {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    String key = UUID.randomUUID().toString();
    Browser tab = shopper.browser();

    List<Answer> answers = Browser.atOnce(() -> pay(tab, order.number(), key), () -> pay(tab, order.number(), key));
    JsonNode later = started(pay(tab, order.number(), key));

    assertThat(answers).extracting(Answer::status).contains(201).containsOnly(201, 409);
    assertThat(answers)
        .filteredOn(answer -> answer.status() == 409)
        .extracting(Answer::code)
        .containsOnly("payment_being_created");
    assertThat(later.required("attempt").asInt()).isEqualTo(2);
    assertThat(paying.attemptsOf(order)).isEqualTo(2);
    for (Answer answer : answers) {
      if (answer.status() == 201) {
        assertThat(started(answer).required("razorpayOrderId").asString())
            .isEqualTo(later.required("razorpayOrderId").asString());
      }
    }
  }

  /**
   * T10: once another attempt holds money, the key of a dismissed attempt sent again gets no window to pay with. A tab
   * that sends its start again, as a browser does after a lost answer, would otherwise pay the order a second time.
   */
  @Test
  void theKeyOfADismissedAttemptOpensNoWindowOnceAnotherHoldsMoney() {
    Placed order = paying.waiting(shopper);
    String dismissedKey = UUID.randomUUID().toString();
    JsonNode dismissed = started(pay(shopper.browser(), order.number(), dismissedKey));
    String retried = paying.begin(shopper, order);
    Answer waiting = check(shopper, order, paid(retried, Map.of("outcome", "authorized")));
    assertThat(waiting.status()).as(waiting.body()).isEqualTo(200);
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "AUTHORIZED");
    Map<String, Object> before = paying.attemptOf(order, 1);

    Answer again = pay(shopper.browser(), order.number(), dismissedKey);

    assertRefused(again, 409, "payment_being_checked");
    assertThat(again.body()).doesNotContain(dismissed.required("razorpayOrderId").asString());
    assertThat(paying.attemptOf(order, 1)).isEqualTo(before).containsEntry("status", "CREATED");
    assertThat(paying.attemptsOf(order)).isEqualTo(2);
  }

  /**
   * T7: another shopper can neither start a payment of the order nor read it, and gets exactly what a number that no
   * order has gets. The owner's attempts stay as they were.
   */
  @Test
  void anotherShopperCannotTryAgain() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    Map<String, Object> first = paying.attemptOf(order, 1);
    Person other = people.shopper(port);

    Answer theirs = pay(other.browser(), order.number(), UUID.randomUUID().toString());
    Answer none = pay(other.browser(), "PK2612-99999", UUID.randomUUID().toString());
    Answer read = other.browser().get("/api/v1/orders/" + order.number());
    Answer readNone = other.browser().get("/api/v1/orders/PK2612-99999");

    assertRefused(theirs, 404, "order_not_found");
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertRefused(read, 404, "order_not_found");
    assertThat(withoutRequestId(read.body())).isEqualTo(withoutRequestId(readNone.body()));
    assertThat(read.body()).doesNotContain("payNow", order.number());
    assertThat(paying.attemptsOf(order)).isEqualTo(1);
    assertThat(paying.attemptOf(order, 1)).isEqualTo(first);
  }

  /**
   * T8: every refusal of trying again writes no attempt and asks Razorpay nothing: a fault set before it still waits
   * for the next start of another order.
   */
  @Test
  void aRefusalAsksRazorpayNothing() {
    UserId of = new UserId(shopper.id());
    Placed cash = paying.walk.placed(true, of);
    Placed confirmed = paying.walk.at(OrderStatus.CONFIRMED, false, of, ADMIN);
    Placed cancelled = paying.walk.at(OrderStatus.CANCELLED, false, of, ADMIN);
    Placed late =
        paying.walk.placedAt(
            false, of, Instant.now().minus(Duration.ofMinutes(24)).truncatedTo(ChronoUnit.MILLIS), UUID.randomUUID());
    Placed usedUp = paying.waiting(shopper);
    for (int attempt = 1; attempt <= 10; attempt++) {
      paying.begin(shopper, usedUp);
    }
    Placed checked = paying.waiting(shopper);
    check(shopper, checked, paid(paying.begin(shopper, checked), Map.of("outcome", "authorized")));
    assertThat(paying.attemptOf(checked, 1)).containsEntry("status", "AUTHORIZED");

    for (var refused :
        List.of(
            Map.entry(cash, "order_not_awaiting_payment"),
            Map.entry(confirmed, "order_not_awaiting_payment"),
            Map.entry(cancelled, "order_not_awaiting_payment"),
            Map.entry(late, "payment_too_late"),
            Map.entry(usedUp, "payment_attempts_used_up"),
            Map.entry(checked, "payment_being_checked"))) {
      Placed order = refused.getKey();
      int before = paying.attemptsOf(order);
      RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));

      assertRefused(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()), 409, refused.getValue());

      assertThat(paying.attemptsOf(order)).as(refused.getValue()).isEqualTo(before);
      Placed next = paying.waiting(shopper);
      assertRefused(pay(shopper.browser(), next.number(), UUID.randomUUID().toString()), 503, "payment_unavailable");
    }
  }

  /** T9: trying again does not move the time to pay, which is counted from placing. */
  @Test
  void tryingAgainDoesNotMoveTheTimeToPay() {
    Instant placedAt = Instant.now().minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.MILLIS);
    Placed order = paying.walk.placedAt(false, new UserId(shopper.id()), placedAt, UUID.randomUUID());

    JsonNode first = started(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));
    JsonNode second = started(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));

    Instant payBefore = placedAt.plus(Duration.ofMinutes(25));
    assertThat(Instant.parse(first.required("payBefore").asString())).isEqualTo(payBefore);
    assertThat(Instant.parse(second.required("payBefore").asString())).isEqualTo(payBefore);
    assertThat(second.required("attempt").asInt()).isEqualTo(2);
  }

  private static JsonNode started(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body());
  }
}
