package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.withoutRequestId;
import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.order.internal.Paying.check;
import static com.polluxkart.order.internal.Paying.paid;
import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.ServiceCalls;
import com.polluxkart.Statements;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Whether "Pay now" would start a payment of an order (#141): the order's answer says {@code payNow} and
 * {@code payBefore}, and every answer agrees with what {@code POST .../payments} does right after. The ids are those of
 * docs/design/test/issue-141-retry-payment.md.
 */
@IntegrationTest
class PayNowTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  /** What starting a payment answers right after each answer of the order. */
  private static final Map<String, String> STARTING =
      Map.of(
          "YES", "201",
          "NOT_WAITING", "order_not_awaiting_payment",
          "BEING_CHECKED", "payment_being_checked",
          "TOO_LATE", "payment_too_late",
          "ATTEMPTS_USED_UP", "payment_attempts_used_up");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private ApplicationContext shop;
  @Autowired private Statements statements;
  @Autowired private ServiceCalls calls;
  @Autowired private InventoryApi inventory;
  @Autowired private ShopperOrders shopperOrders;
  @Autowired private PaymentApi payments;
  @Autowired private PaidOrders paidOrders;

  private Paying paying;
  private Person shopper;
  private UserId of;

  @BeforeEach
  void aShopper() {
    paying = new Paying(shop, people, port);
    shopper = people.shopper(port);
    of = new UserId(shopper.id());
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  /** V1: an order that waits, with no attempt: "Pay now", until 25 minutes after it was placed. Nothing written. */
  @Test
  void anOrderThatWaitsCanBePaidNow() {
    Instant placedAt = Instant.now().minus(Duration.ofMinutes(3)).truncatedTo(ChronoUnit.MILLIS);
    Placed order = paying.walk.placedAt(false, of, placedAt, UUID.randomUUID());
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));

    JsonNode read = read(order);

    assertThat(read.required("payNow").asString()).isEqualTo("YES");
    assertThat(Instant.parse(read.required("payBefore").asString())).isEqualTo(placedAt.plus(Duration.ofMinutes(25)));
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM payment.payables WHERE order_id = ?", Integer.class, order.id().value()))
        .isZero();
    assertThat(paying.attemptsOf(order)).isZero();
    // The fault still waits: the read asked Razorpay nothing.
    Answer next = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());
    assertThat(next.status()).as(next.body()).isEqualTo(503);
    agrees(order, "YES");
  }

  /** V2: after a dismissed attempt, and after one that Razorpay did not create, it can be paid again. */
  @Test
  void anOrderCanBePaidAgainAfterAnAttemptThatDidNotPay() {
    Placed dismissed = paying.waiting(shopper);
    paying.begin(shopper, dismissed);
    Placed failed = paying.waiting(shopper);
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));
    assertThat(pay(shopper.browser(), failed.number(), UUID.randomUUID().toString()).status()).isEqualTo(503);
    assertThat(paying.attemptOf(failed, 1)).containsEntry("status", "NOT_CREATED");

    agrees(dismissed, "YES");
    agrees(failed, "YES");
  }

  /** V3: an order that does not wait for an online payment has nothing to pay, no time to pay, and asks payment nothing. */
  @Test
  void anOrderThatDoesNotWaitHasNothingToPay() {
    Placed cash = paying.walk.placed(true, of);
    Placed confirmed = paying.walk.at(OrderStatus.CONFIRMED, false, of, ADMIN);
    Placed cancelled = paying.walk.at(OrderStatus.CANCELLED, false, of, ADMIN);
    Placed moneyIn = paying.walk.placed(false, of);
    database.update("UPDATE orders.orders SET payment_status = 'CAPTURED' WHERE id = ?", moneyIn.id().value());

    for (Placed order : List.of(cash, confirmed, cancelled, moneyIn)) {
      List<String> asked = calls.causedBy(() -> read(order));
      long queries = statements.causedBy(() -> read(order), "payment");
      JsonNode read = read(order);

      assertThat(read.required("payNow").asString()).as(order.number()).isEqualTo("NOT_WAITING");
      assertThat(read.required("payBefore").isNull()).as(order.number()).isTrue();
      assertThat(asked).as(order.number()).noneMatch(call -> call.startsWith("Payments."));
      assertThat(queries).as(order.number()).isZero();
      agrees(order, "NOT_WAITING");
    }
  }

  /** V4: with less than 2 minutes left of the time to pay it is too late, and with a little more it is not. */
  @Test
  void theLastTwoMinutesAreTooLate() {
    Instant lateAt = Instant.now().minus(Duration.ofMinutes(23).plusSeconds(1)).truncatedTo(ChronoUnit.MILLIS);
    Placed late = paying.walk.placedAt(false, of, lateAt, UUID.randomUUID());
    Placed justInTime =
        paying.walk.placedAt(false, of, Instant.now().minus(Duration.ofMinutes(22).plusSeconds(55)), UUID.randomUUID());
    Placed longAgo = paying.walk.placedAt(false, of, Instant.now().minus(Duration.ofHours(2)), UUID.randomUUID());

    JsonNode read = read(late);

    assertThat(read.required("payNow").asString()).isEqualTo("TOO_LATE");
    assertThat(Instant.parse(read.required("payBefore").asString())).isEqualTo(lateAt.plus(Duration.ofMinutes(25)));
    agrees(late, "TOO_LATE");
    agrees(longAgo, "TOO_LATE");
    agrees(justInTime, "YES");
  }

  /** V5: ten attempts are every attempt, and nine are not. */
  @Test
  void tenAttemptsAreUsedUp() {
    Placed order = paying.waiting(shopper);
    for (int attempt = 1; attempt <= 9; attempt++) {
      paying.begin(shopper, order);
    }

    assertThat(payNowOf(order)).isEqualTo("YES");
    paying.begin(shopper, order);

    agrees(order, "ATTEMPTS_USED_UP");
    assertThat(paying.attemptsOf(order)).isEqualTo(10);
  }

  /**
   * V6: an attempt with money, authorized, or of another amount, is being checked, also when the time to pay is over
   * and with ten attempts. One captured for an order whose stock went back holds it again and confirms the order
   * (#144), which then waits for no payment.
   */
  @Test
  void aPaymentWithMoneyIsBeingChecked() {
    Placed authorized = paying.waiting(shopper);
    check(shopper, authorized, paid(paying.begin(shopper, authorized), Map.of("outcome", "authorized")));
    Placed mismatched = paying.waiting(shopper);
    check(
        shopper,
        mismatched,
        paid(paying.begin(shopper, mismatched), Map.of("outcome", "captured", "amount", TOTAL - 1)));
    Placed captured = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, captured);
    inventory.release(
        new ReservationId(
            database.queryForObject(
                "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, captured.id().value())));
    check(shopper, captured, paid(razorpayOrder));
    Placed tenth = paying.waiting(shopper);
    String last = null;
    for (int attempt = 1; attempt <= 10; attempt++) {
      last = paying.begin(shopper, tenth);
    }
    check(shopper, tenth, paid(last, Map.of("outcome", "authorized")));

    assertThat(paying.attemptOf(authorized, 1)).containsEntry("status", "AUTHORIZED");
    assertThat(paying.attemptOf(mismatched, 1)).containsEntry("status", "MISMATCHED");
    assertThat(paying.attemptOf(captured, 1)).containsEntry("status", "CAPTURED");
    assertThat(paying.attemptOf(tenth, 10)).containsEntry("status", "AUTHORIZED");
    for (Placed order : List.of(authorized, mismatched, tenth)) {
      agrees(order, "BEING_CHECKED");
    }
    agrees(captured, "NOT_WAITING");

    // Past the time to pay, as the shop's clock will be half an hour later: still being checked, and an order
    // without money is too late.
    Placed unpaid = paying.waiting(shopper);
    paying.begin(shopper, unpaid);
    var later =
        new OrderPayments(
            shopperOrders, payments, paidOrders, Clock.offset(Clock.systemUTC(), Duration.ofMinutes(30)));
    assertThat(later.canPay(shopperOrders.one(of, authorized.number())).payNow()).isEqualTo(PayNow.BEING_CHECKED);
    assertThat(later.canPay(shopperOrders.one(of, unpaid.number())).payNow()).isEqualTo(PayNow.TOO_LATE);
  }

  /** V8: the read of an order that waits asks payment once, with one query, and asks Razorpay nothing. */
  @Test
  void theReadOfAnOrderThatWaitsAsksPaymentOnce() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    paying.begin(shopper, order);

    List<String> asked = calls.causedBy(() -> read(order));
    long queries = statements.causedBy(() -> read(order), "payment");

    assertThat(asked).filteredOn(call -> call.startsWith("Payments.")).containsExactly("Payments.nextAttempt");
    assertThat(queries).isEqualTo(1);
  }

  /** V9: another shopper reads nothing of the order, exactly as of a number that no order has. */
  @Test
  void anotherShopperReadsNothing() {
    Placed order = paying.waiting(shopper);
    Person other = people.shopper(port);

    Answer theirs = other.browser().get("/api/v1/orders/" + order.number());
    Answer none = other.browser().get("/api/v1/orders/PK2612-99999");

    assertThat(theirs.status()).isEqualTo(404);
    assertThat(theirs.code()).isEqualTo("order_not_found");
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(theirs.body()).doesNotContain("payNow", "payBefore");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /**
   * V7: the order's answer is this, and starting a payment right after it does what the answer said: 201 for YES, and
   * for each other answer its refusal. A start that succeeds is a new attempt, as a press of "Pay now" is.
   */
  private void agrees(Placed order, String payNow) {
    assertThat(payNowOf(order)).as(order.number()).isEqualTo(payNow);
    Answer started = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());
    String expected = STARTING.get(payNow);
    if (expected.equals("201")) {
      assertThat(started.status()).as(started.body()).isEqualTo(201);
    } else {
      assertThat(started.status()).as(started.body()).isEqualTo(409);
      assertThat(started.code()).as(order.number()).isEqualTo(expected);
    }
  }

  private String payNowOf(Placed order) {
    return read(order).required("payNow").asString();
  }

  private JsonNode read(Placed order) {
    Answer answer = shopper.browser().get("/api/v1/orders/" + order.number());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
