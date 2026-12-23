package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.UserId;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * When Razorpay fails while a payment starts (#138): the attempt is closed with why, the shopper gets a clean 503, and a
 * new key starts the next attempt. Nothing is sent to Razorpay twice, and no transaction is open while it is asked.
 * The tests' settings give Razorpay 2 seconds to answer. The ids are those of the test plan,
 * docs/design/test/issue-138-create-razorpay-payment.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentFailuresTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private OrderWalk walk;
  private Person shopper;
  private Placed order;

  @BeforeEach
  void anOrderWaitsForItsPayment() {
    walk = new OrderWalk(database, transactions, states);
    shopper = people.shopper(port);
    order = walk.placedAt(false, new UserId(shopper.id()), Instant.now().truncatedTo(ChronoUnit.MILLIS), UUID.randomUUID());
  }

  /** F8: whatever happened, no line of the log holds the key secret, alone or as Razorpay's header carries it. */
  @AfterEach
  void theLogNeverHoldsTheSecret(CapturedOutput output) {
    RazorpayStandIn.answerAgain();
    String header =
        Base64.getEncoder()
            .encodeToString(
                (RazorpayStandIn.KEY_ID + ":" + RazorpayStandIn.KEY_SECRET).getBytes(StandardCharsets.UTF_8));
    assertThat(output).doesNotContain(RazorpayStandIn.KEY_SECRET).doesNotContain(header);
  }

  /** F1: no answer in time closes the attempt as timed out, and a new key then starts attempt 2. */
  @Test
  void aLateAnswerClosesTheAttemptAndANewKeyTriesAgain(CapturedOutput output) {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("delay_ms", 3000, "times", 1));
    long started = System.nanoTime();

    Answer late = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    assertThat(late.status()).isEqualTo(503);
    assertThat(late.code()).isEqualTo("payment_unavailable");
    assertThat(attempt(1)).containsEntry("status", "NOT_CREATED").containsEntry("failure", "TIMED_OUT");
    assertThat(output).contains("\"event\":\"razorpay_unavailable\"");

    Answer again = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(again.status()).as(again.body()).isEqualTo(201);
    assertThat(JSON.readTree(again.body()).required("attempt").asInt()).isEqualTo(2);
    assertThat(attempt(2)).containsEntry("status", "CREATED");
  }

  /** F2: a lost connection closes the attempt, and the request is not sent again by itself. */
  @Test
  void aLostConnectionIsNotSentAgain() {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("drop", true, "times", 1));

    Answer lost = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(lost.status()).isEqualTo(503);
    assertThat(lost.code()).isEqualTo("payment_unavailable");
    assertThat(attempt(1)).containsEntry("status", "NOT_CREATED").containsEntry("failure", "UNREACHABLE");
    // Sent twice, the second would have found the stand-in answering, and created an order with this receipt.
    assertThat(ordersAtRazorpayFor(1)).isEmpty();
  }

  /** F3: Razorpay that is busy, or failing, closes the attempt as busy. */
  @ParameterizedTest
  @ValueSource(ints = {429, 500, 502, 503, 504})
  void aBusyRazorpayClosesTheAttempt(int status) {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", status, "times", 1));

    Answer busy = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    assertThat(busy.status()).isEqualTo(503);
    assertThat(busy.code()).isEqualTo("payment_unavailable");
    assertThat(attempt(1)).containsEntry("status", "NOT_CREATED").containsEntry("failure", "BUSY");
  }

  /** F4: the key of a closed attempt answers 503 again, and asks Razorpay no more. */
  @Test
  void theKeyOfAClosedAttemptAsksNoMore() {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));
    String key = UUID.randomUUID().toString();
    pay(shopper.browser(), order.number(), key);

    Answer again = pay(shopper.browser(), order.number(), key);

    assertThat(again.status()).isEqualTo(503);
    assertThat(again.code()).isEqualTo("payment_unavailable");
    assertThat(attempts()).isEqualTo(1);
    assertThat(ordersAtRazorpayFor(1)).isEmpty();
  }

  /** F5: the key of an attempt that is still asking Razorpay answers that it is at work, and changes nothing. */
  @Test
  void theKeyOfAnAttemptAtWorkWaits() {
    UUID key = UUID.randomUUID();
    creating(key, Instant.now().minusSeconds(10));
    Map<String, Object> before = attempt(1);

    Answer answer = pay(shopper.browser(), order.number(), key.toString());

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("payment_being_created");
    assertThat(attempt(1)).isEqualTo(before);
  }

  /** F6: the key of an attempt that died on its way closes it as abandoned, without asking Razorpay. */
  @Test
  void theKeyOfAnAttemptThatDiedClosesIt() {
    UUID key = UUID.randomUUID();
    creating(key, Instant.now().minusSeconds(31));

    Answer answer = pay(shopper.browser(), order.number(), key.toString());

    assertThat(answer.status()).isEqualTo(503);
    assertThat(answer.code()).isEqualTo("payment_unavailable");
    assertThat(attempt(1)).containsEntry("status", "NOT_CREATED").containsEntry("failure", "ABANDONED");
    assertThat(ordersAtRazorpayFor(1)).isEmpty();
  }

  /**
   * F7: while Razorpay takes a second to answer, no connection of the shop waits inside a transaction, so a slow
   * Razorpay holds no lock and no connection.
   */
  @Test
  void noTransactionIsOpenWhileRazorpayIsAsked() throws Exception {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("delay_ms", 1500, "times", 1));
    var paying =
        CompletableFuture.supplyAsync(() -> pay(shopper.browser(), order.number(), UUID.randomUUID().toString()));
    waitUntilTheAttemptIsAtWork();

    List<String> waiting =
        database.queryForList(
            """
            SELECT state FROM pg_stat_activity
             WHERE usename = 'pk_app' AND datname = current_database() AND pid <> pg_backend_pid()
               AND state LIKE 'idle in transaction%'
            """,
            String.class);

    assertThat(waiting).isEmpty();
    Answer answer = paying.get();
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
  }

  /** F9: the answer of a failure says what happened in the shop's own words, and nothing of Razorpay's. */
  @Test
  void aFailureIsAnsweredInTheShopsOwnWords() {
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 502, "times", 1));

    Answer answer = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());

    JsonNode problem = JSON.readTree(answer.body());
    assertThat(problem.required("status").asInt()).isEqualTo(503);
    assertThat(problem.required("code").asString()).isEqualTo("payment_unavailable");
    assertThat(problem.required("requestId").asString()).isNotBlank();
    assertThat(answer.body())
        .doesNotContain("rzp_")
        .doesNotContain(RazorpayStandIn.KEY_SECRET)
        .doesNotContainIgnoringCase("razorpay");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** An attempt that started at this moment and has not heard from Razorpay, as a request that died leaves it. */
  private void creating(UUID key, Instant startedAt) {
    database.update(
        "INSERT INTO payment.payables (order_id, amount_paise, currency, attempts, first_asked_at) VALUES (?, 2999900, 'INR', 0, ?)",
        order.id().value(),
        Timestamp.from(startedAt));
    database.update("UPDATE payment.payables SET attempts = 1 WHERE order_id = ?", order.id().value());
    database.update(
        """
        INSERT INTO payment.payments (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
        VALUES (?, 1, ?, 2999900, 'INR', 'CREATING', ?)
        """,
        order.id().value(),
        key,
        Timestamp.from(startedAt));
  }

  private void waitUntilTheAttemptIsAtWork() throws InterruptedException {
    for (int i = 0; i < 100 && attempts() == 0; i++) {
      Thread.sleep(20);
    }
    assertThat(attempts()).as("the attempt began").isEqualTo(1);
    Thread.sleep(300);
    assertThat(attempt(1)).as("Razorpay is still asked").containsEntry("status", "CREATING");
  }

  private int attempts() {
    return database.queryForObject(
        "SELECT count(*) FROM payment.payments WHERE order_id = ?", Integer.class, order.id().value());
  }

  private Map<String, Object> attempt(int number) {
    return database.queryForMap(
        "SELECT * FROM payment.payments WHERE order_id = ? AND attempt = ?", order.id().value(), number);
  }

  private List<JsonNode> ordersAtRazorpayFor(int number) {
    String receipt = attempt(number).get("id").toString();
    var found = new java.util.ArrayList<JsonNode>();
    RazorpayStandIn.api("GET", "/v1/orders?receipt=" + receipt, null).json().required("items").forEach(found::add);
    return found;
  }
}
