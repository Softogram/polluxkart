package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static com.polluxkart.order.Checkout.withoutRequestId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.StartOutcome;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starting a payment of an order (#138), against the stand-in for Razorpay: exactly the order's stored total, only for
 * the shopper's own order that waits for its payment, and once for each key. The ids are those of the test plan,
 * docs/design/test/issue-138-create-razorpay-payment.md.
 *
 * <p>Most orders are written as placing writes them, by {@link OrderWalk}, at a moment of the test's choice. P1 places
 * one through checkout, as the checkout page does.
 */
@IntegrationTest
class PaymentCreationTest {

  private static final JsonMapper JSON = new JsonMapper();

  /** Pincodes that no other test uses: 410000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(410_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  /** What every order of {@link OrderWalk} costs. */
  private static final long TOTAL = 2_999_900L;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private PaymentApi payments;
  @Autowired private PaymentDataApi paymentData;
  @Autowired private ShopperOrders shopperOrders;
  @Autowired private PaidOrders paidOrders;

  private OrderWalk walk;

  @BeforeEach
  void walks() {
    walk = new OrderWalk(database, transactions, states);
  }

  @AfterEach
  void asANewShopHasIt() {
    Areas.asANewShopHasThem(database);
  }

  /**
   * P1: an order placed online through checkout gets a Razorpay order for exactly its stored total, with its attempt
   * as the receipt and its number as a note.
   */
  @Test
  void anOrderPlacedOnlineGetsARazorpayOrderForItsStoredTotal() {
    Store store = new Store(people.admin(port).browser(), database);
    String phone = store.phone("Galaxy A56").get(0);
    store.receive(phone, 5);
    String pincode = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(pincode + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    Person shopper = people.shopper(port);
    Browser browser = shopper.browser();
    add(browser, phone, 2);
    String home = address(browser, "UTTAR_PRADESH", pincode);
    long total = totalOf(browser, home, "ONLINE");
    String number =
        placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total)).required("number").asString();
    UUID order = idOf(database, number);

    Answer answer = pay(browser, number, UUID.randomUUID().toString());

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    JsonNode started = JSON.readTree(answer.body());
    assertThat(started.propertyNames())
        .containsExactly(
            "attempt", "keyId", "razorpayOrderId", "amountPaise", "currency", "payBefore", "secondsLeft");
    assertThat(started.required("attempt").asInt()).isEqualTo(1);
    assertThat(started.required("keyId").asString()).isEqualTo(RazorpayStandIn.KEY_ID);
    assertThat(started.required("amountPaise").asLong())
        .isEqualTo(total)
        .isEqualTo(database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order));
    assertThat(started.required("currency").asString()).isEqualTo("INR");
    String razorpayOrder = started.required("razorpayOrderId").asString();
    assertThat(razorpayOrder).matches("order_[A-Za-z0-9]{14}");

    JsonNode atRazorpay = RazorpayStandIn.api("GET", "/v1/orders/" + razorpayOrder, null).json();
    Map<String, Object> attempt = database.queryForMap("SELECT * FROM payment.payments WHERE order_id = ?", order);
    assertThat(atRazorpay.required("amount").asLong()).isEqualTo(total);
    assertThat(atRazorpay.required("currency").asString()).isEqualTo("INR");
    assertThat(atRazorpay.required("status").asString()).isEqualTo("created");
    assertThat(atRazorpay.required("receipt").asString()).isEqualTo(attempt.get("id").toString());
    assertThat(atRazorpay.required("notes").required("order_number").asString()).isEqualTo(number);
    assertThat(attempt.get("status")).isEqualTo("CREATED");
    assertThat(attempt.get("razorpay_order_id")).isEqualTo(razorpayOrder);
    assertThat(attempt.get("amount_paise")).isEqualTo(total);
    assertThat(attempt.get("attempt")).isEqualTo(1);
    assertThat(database.queryForObject("SELECT amount_paise FROM payment.payables WHERE order_id = ?", Long.class, order))
        .isEqualTo(total);
  }

  /** P2: an amount in the body is not read. The Razorpay order holds the stored total. */
  @Test
  void anAmountFromThePageChangesNothing() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());

    Answer answer =
        shopper
            .browser()
            .postOnce(path(order), UUID.randomUUID().toString(), Map.of("amountPaise", 100, "amount", 100));

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    JsonNode started = JSON.readTree(answer.body());
    assertThat(started.required("amountPaise").asLong()).isEqualTo(TOTAL);
    assertThat(razorpayAmountOf(started)).isEqualTo(TOTAL);
  }

  /** P3: the same key twice is one attempt and one Razorpay order. */
  @Test
  void theSameKeyAgainAnswersWithTheSameAttempt() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    String key = UUID.randomUUID().toString();

    JsonNode first = JSON.readTree(pay(shopper.browser(), order.number(), key).body());
    Answer again = pay(shopper.browser(), order.number(), key);

    assertThat(again.status()).isEqualTo(201);
    JsonNode second = JSON.readTree(again.body());
    assertThat(second.required("attempt").asInt()).isEqualTo(1);
    assertThat(second.required("razorpayOrderId").asString()).isEqualTo(first.required("razorpayOrderId").asString());
    assertThat(attemptsOf(order)).isEqualTo(1);
    assertThat(receiptsAtRazorpay(order)).hasSize(1);
  }

  /** P16: one key for two orders of the shopper starts an attempt of each, with a Razorpay order of each. */
  @Test
  void oneKeyForTwoOrdersStartsAnAttemptOfEach() {
    Person shopper = people.shopper(port);
    Placed first = awaiting(shopper, Instant.now());
    Placed second = awaiting(shopper, Instant.now());
    String key = UUID.randomUUID().toString();

    JsonNode one = JSON.readTree(pay(shopper.browser(), first.number(), key).body());
    Answer other = pay(shopper.browser(), second.number(), key);

    assertThat(other.status()).as(other.body()).isEqualTo(201);
    JsonNode two = JSON.readTree(other.body());
    assertThat(two.required("razorpayOrderId").asString()).isNotEqualTo(one.required("razorpayOrderId").asString());
    assertThat(attemptsOf(first)).isEqualTo(1);
    assertThat(attemptsOf(second)).isEqualTo(1);
    assertThat(receiptsAtRazorpay(second)).containsExactly(two.required("razorpayOrderId").asString());
  }

  /** P4: a new key starts the order's next attempt, and leaves the first as it was. */
  @Test
  void aNewKeyStartsTheNextAttempt() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    JsonNode first = JSON.readTree(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()).body());
    Map<String, Object> firstRow = attemptRow(order, 1);

    JsonNode second = JSON.readTree(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()).body());

    assertThat(second.required("attempt").asInt()).isEqualTo(2);
    assertThat(second.required("razorpayOrderId").asString())
        .isNotEqualTo(first.required("razorpayOrderId").asString());
    assertThat(attemptRow(order, 1)).isEqualTo(firstRow);
    assertThat(razorpayAmountOf(second)).isEqualTo(TOTAL);
  }

  /** P5: another shopper's order answers exactly as a number that no order has, and nothing is written. */
  @Test
  void anotherShoppersOrderIsNotFoundAndNothingIsWritten() {
    Person owner = people.shopper(port);
    Person other = people.shopper(port);
    Placed order = awaiting(owner, Instant.now());

    Answer theirs = pay(other.browser(), order.number(), UUID.randomUUID().toString());
    Answer none = pay(other.browser(), "PK2612-99999", UUID.randomUUID().toString());

    assertThat(theirs.status()).isEqualTo(404);
    assertThat(theirs.code()).isEqualTo("order_not_found");
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(nothingWrittenFor(order)).isTrue();
  }

  /** P6: without a session, without a key, or with a key that is no UUID, nothing is written. */
  @Test
  void aRequestWithoutASessionOrAKeyIsRefused() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());

    Answer anybody = new Browser(port).postOnce(path(order), UUID.randomUUID().toString(), Map.of());
    Answer noKey = shopper.browser().post(path(order), Map.of());
    Answer wrongKey = pay(shopper.browser(), order.number(), "not-a-uuid");

    assertThat(anybody.status()).isEqualTo(401);
    assertThat(anybody.code()).isEqualTo("unauthenticated");
    assertThat(noKey.status()).isEqualTo(400);
    assertThat(noKey.code()).isEqualTo("validation_failed");
    assertThat(noKey.body()).contains("\"field\":\"Idempotency-Key\"");
    assertThat(wrongKey.status()).isEqualTo(400);
    assertThat(wrongKey.code()).isEqualTo("validation_failed");
    assertThat(nothingWrittenFor(order)).isTrue();
  }

  /** P7: a cash order, a confirmed order and a cancelled one do not wait for a payment, and nothing is written. */
  @Test
  void anOrderThatDoesNotWaitForItsPaymentIsRefused() {
    Person shopper = people.shopper(port);
    UserId of = new UserId(shopper.id());
    Placed cash = walk.placed(true, of);
    Placed confirmed = walk.at(OrderStatus.CONFIRMED, false, of, ADMIN);
    Placed cancelled = walk.at(OrderStatus.CANCELLED, false, of, ADMIN);

    for (Placed order : List.of(cash, confirmed, cancelled)) {
      String before = statusOf(order);

      Answer answer = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

      assertThat(answer.status()).as(order.number()).isEqualTo(409);
      assertThat(answer.code()).isEqualTo("order_not_awaiting_payment");
      assertThat(nothingWrittenFor(order)).isTrue();
      assertThat(statusOf(order)).isEqualTo(before);
    }
  }

  /**
   * P7b: an order that still waits but whose money is in, as between Razorpay's capture and its move to CONFIRMED
   * (#139), is not paid a second time, and nothing is written.
   */
  @Test
  void anOrderWhoseMoneyIsInIsNotPaidAgain() {
    Person shopper = people.shopper(port);
    Placed captured = walk.placed(false, new UserId(shopper.id()));
    database.update("UPDATE orders.orders SET payment_status = 'CAPTURED' WHERE id = ?", captured.id().value());

    Answer answer = pay(shopper.browser(), captured.number(), UUID.randomUUID().toString());

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("order_not_awaiting_payment");
    assertThat(nothingWrittenFor(captured)).isTrue();
  }

  /** P8: the time to pay ends 25 minutes after the order was placed. */
  @Test
  void theTimeToPayEndsTwentyFiveMinutesAfterTheOrder() {
    Person shopper = people.shopper(port);
    Instant placedAt = Instant.now().minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.MILLIS);
    Placed order = awaiting(shopper, placedAt);

    JsonNode started = JSON.readTree(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()).body());

    assertThat(Instant.parse(started.required("payBefore").asString()))
        .isEqualTo(placedAt.plus(Duration.ofMinutes(25)));
    assertThat(started.required("secondsLeft").asLong()).isBetween(895L, 900L);
  }

  /** P9: with less than 2 minutes left to pay, nothing is started. */
  @Test
  void aPaymentNeedsTwoMinutesLeft() {
    Person shopper = people.shopper(port);
    Placed late = awaiting(shopper, Instant.now().minus(Duration.ofMinutes(23).plusSeconds(1)));
    Placed justInTime = awaiting(shopper, Instant.now().minus(Duration.ofMinutes(22).plusSeconds(55)));

    Answer refused = pay(shopper.browser(), late.number(), UUID.randomUUID().toString());
    Answer started = pay(shopper.browser(), justInTime.number(), UUID.randomUUID().toString());

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("payment_too_late");
    assertThat(nothingWrittenFor(late)).isTrue();
    assertThat(started.status()).as(started.body()).isEqualTo(201);
  }

  /** P10: an order has at most 10 attempts. */
  @Test
  void anOrderHasAtMostTenAttempts() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    for (int attempt = 1; attempt <= 10; attempt++) {
      Answer answer = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());
      assertThat(JSON.readTree(answer.body()).required("attempt").asInt()).isEqualTo(attempt);
    }

    Answer eleventh = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(eleventh.status()).isEqualTo(409);
    assertThat(eleventh.code()).isEqualTo("payment_attempts_used_up");
    assertThat(attemptsOf(order)).isEqualTo(10);
  }

  /** P11: ten keys at the same moment take the numbers 1 to 10, each once. */
  @Test
  void tenKeysAtOnceTakeTenNumbers() throws Exception {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());

    List<Answer> answers =
        atOnce(10, i -> () -> pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));

    assertThat(answers).extracting(Answer::status).containsOnly(201);
    assertThat(answers)
        .extracting(answer -> JSON.readTree(answer.body()).required("attempt").asInt())
        .containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    assertThat(attemptsOf(order)).isEqualTo(10);
  }

  /** P12: one key ten times at the same moment is one attempt. */
  @Test
  void oneKeyTenTimesAtOnceIsOneAttempt() throws Exception {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    String key = UUID.randomUUID().toString();

    List<Answer> answers = atOnce(10, i -> () -> pay(shopper.browser(), order.number(), key));

    assertThat(answers).extracting(Answer::status).containsOnly(201, 409).contains(201);
    assertThat(answers)
        .filteredOn(answer -> answer.status() == 409)
        .extracting(Answer::code)
        .containsOnly("payment_being_created");
    assertThat(attemptsOf(order)).isEqualTo(1);
    assertThat(receiptsAtRazorpay(order)).hasSize(1);
  }

  /** P13: starting a payment moves nothing of the order. */
  @Test
  void startingAPaymentMovesNothingOfTheOrder() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    Map<String, Object> before = orderRow(order);

    pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(orderRow(order)).isEqualTo(before);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM orders.order_status_history WHERE order_id = ?", Integer.class, order.id().value()))
        .isEqualTo(1);
  }

  /**
   * P14: payment keeps the amount that it was first asked for an order. Asked for another, it refuses, and writes and
   * asks Razorpay nothing. An order's total never changes, so only a mistake of the order service could ask so.
   */
  @Test
  void paymentRefusesAnotherAmountForAnOrder() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThatThrownBy(
            () ->
                payments.start(
                    new StartPayment(order.id(), order.number(), new Money(TOTAL - 1), UUID.randomUUID())))
        .isInstanceOf(IllegalStateException.class);
    assertThat(attemptsOf(order)).isEqualTo(1);
    assertThat(receiptsAtRazorpay(order)).hasSize(1);
  }

  /**
   * P15: order shows no window for an answer of payment with another amount or currency than the order's total. Only a
   * mistake of payment could answer so, so payment is played here by the test.
   */
  @Test
  void orderRefusesAPaymentOfAnotherAmount() {
    Person shopper = people.shopper(port);
    Placed order = awaiting(shopper, Instant.now());
    for (StartedPayment wrong :
        List.of(
            new StartedPayment(
                StartOutcome.CREATED, 1, "order_Qs9vE2kXb1T0aZ", RazorpayStandIn.KEY_ID, new Money(TOTAL - 1), "INR"),
            new StartedPayment(
                StartOutcome.CREATED, 1, "order_Qs9vE2kXb1T0aZ", RazorpayStandIn.KEY_ID, new Money(TOTAL), "USD"))) {
      var orderPayments = new OrderPayments(shopperOrders, answering(wrong), paidOrders, Clock.systemUTC());

      assertThatThrownBy(() -> orderPayments.start(new UserId(shopper.id()), order.number(), UUID.randomUUID()))
          .as(wrong.toString())
          .isInstanceOf(IllegalStateException.class);
    }
  }

  /** A3: payment gives the attempts of the orders that it is asked about, the oldest first, and of no other. */
  @Test
  void paymentGivesTheAttemptsOfTheOrdersAskedAboutOnly() {
    Person shopper = people.shopper(port);
    Person other = people.shopper(port);
    Placed mine = awaiting(shopper, Instant.now());
    Placed theirs = awaiting(other, Instant.now());
    pay(shopper.browser(), mine.number(), UUID.randomUUID().toString());
    pay(shopper.browser(), mine.number(), UUID.randomUUID().toString());
    pay(other.browser(), theirs.number(), UUID.randomUUID().toString());

    List<SavedPayment> found = paymentData.paymentsOf(List.of(mine.id()));

    assertThat(found).extracting(SavedPayment::order).containsOnly(mine.id());
    assertThat(found).extracting(SavedPayment::attempt).containsExactly(1, 2);
    assertThat(found).extracting(SavedPayment::status).containsOnly(AttemptStatus.CREATED);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** Payment, played by the test: it starts every payment with this answer. */
  private static PaymentApi answering(StartedPayment started) {
    return new PaymentApi() {
      @Override
      public StartedPayment start(StartPayment command) {
        return started;
      }

      @Override
      public NextAttempt nextAttempt(OrderId order) {
        throw new AssertionError("nobody asks here");
      }

      @Override
      public VerifiedPayment verify(VerifyPayment command) {
        throw new AssertionError("nothing is checked here");
      }

      @Override
      public MoneyOfOrder moneyOf(OrderId order) {
        throw new AssertionError("no time to pay runs out here");
      }

      @Override
      public List<PaymentCaptured> taken(OrderId order) {
        throw new AssertionError("nothing is refunded here");
      }

      @Override
      public RefundAnswer refund(RefundPayment command) {
        throw new AssertionError("nothing is refunded here");
      }
    };
  }

  private Placed awaiting(Person shopper, Instant placedAt) {
    return walk.placedAt(false, new UserId(shopper.id()), placedAt.truncatedTo(ChronoUnit.MILLIS), UUID.randomUUID());
  }

  static String path(Placed order) {
    return "/api/v1/orders/" + order.number() + "/payments";
  }

  static Answer pay(Browser browser, String number, String key) {
    return browser.postOnce("/api/v1/orders/" + number + "/payments", key, Map.of());
  }

  private static long razorpayAmountOf(JsonNode started) {
    return RazorpayStandIn.api("GET", "/v1/orders/" + started.required("razorpayOrderId").asString(), null)
        .json()
        .required("amount")
        .asLong();
  }

  private int attemptsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM payment.payments WHERE order_id = ?", Integer.class, order.id().value());
  }

  private Map<String, Object> attemptRow(Placed order, int attempt) {
    return database.queryForMap(
        "SELECT * FROM payment.payments WHERE order_id = ? AND attempt = ?", order.id().value(), attempt);
  }

  /** The Razorpay orders that the stand-in holds for the attempts of this order. */
  private List<String> receiptsAtRazorpay(Placed order) {
    List<String> receipts =
        database.queryForList(
            "SELECT id::text FROM payment.payments WHERE order_id = ?", String.class, order.id().value());
    var found = new ArrayList<String>();
    for (String receipt : receipts) {
      for (JsonNode one : RazorpayStandIn.api("GET", "/v1/orders?receipt=" + receipt, null).json().required("items")) {
        found.add(one.required("id").asString());
      }
    }
    return found;
  }

  private boolean nothingWrittenFor(Placed order) {
    return database.queryForObject(
            """
            SELECT (SELECT count(*) FROM payment.payables WHERE order_id = ?)
                 + (SELECT count(*) FROM payment.payments WHERE order_id = ?)
            """,
            Integer.class,
            order.id().value(),
            order.id().value())
        == 0;
  }

  private String statusOf(Placed order) {
    return database.queryForObject(
        "SELECT status || ' ' || payment_status || ' ' || version FROM orders.orders WHERE id = ?",
        String.class,
        order.id().value());
  }

  private Map<String, Object> orderRow(Placed order) {
    Map<String, Object> row =
        database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", order.id().value());
    row.replaceAll((name, value) -> value instanceof Timestamp at ? at.toInstant() : value);
    return row;
  }

  private static <T> List<T> atOnce(int count, IntFunction<Callable<T>> work) throws Exception {
    var gate = new CountDownLatch(1);
    var results = new ArrayList<T>();
    try (var threads = Executors.newFixedThreadPool(count)) {
      var running = new ArrayList<Future<T>>();
      for (int i = 0; i < count; i++) {
        Callable<T> one = work.apply(i);
        running.add(
            threads.submit(
                () -> {
                  gate.await();
                  return one.call();
                }));
      }
      gate.countDown();
      for (Future<T> result : running) {
        results.add(result.get());
      }
    }
    return results;
  }
}
