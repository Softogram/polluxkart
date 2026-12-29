package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.PayingBack.UPI_REFERENCE;
import static com.polluxkart.order.internal.PayingBack.assertPaidBack;
import static com.polluxkart.order.internal.PayingBack.byUpi;
import static com.polluxkart.order.internal.PayingBack.payBack;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.PayingBack.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Admins who record the cash paid back of one order at the same moment (#402): one payback, one change of the payment,
 * one audit entry and one email, whatever arrives. Every race starts behind one gate and runs several rounds. The ids
 * are those of docs/design/test/issue-402-cash-paid-back.md.
 */
@IntegrationTest
class CashPaybackRacesTest {

  private static final int AT_ONCE = 10;

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private PayingBack paying;
  private Shopper shopper;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    paying = new PayingBack(shop, people, port);
    shopper = paying.cancelling.shopper();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    paying.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * R1: a page that sends one press ten times at once, with one key, records the payback once, and every answer is the
   * first.
   */
  @Test
  void tenRequestsWithOneKeyRecordOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = paying.owed(shopper);
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> paying.byUpi(order, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertPaidBack(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertThat(assertPaidBackOnce(order).paybacks()).containsExactly(paying.upiPayback(order));
    }
  }

  /**
   * R2: ten admins at once, each with their own key and their own UPI ID: one records the payback, and nine are told
   * that it is recorded already. The record holds the winner's UPI ID.
   */
  @Test
  void tenRequestsWithTenKeysRecordOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = paying.owed(shopper);
      long total = paying.totalOf(order);
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        String upiId = "admin" + i + ".402@okaxis";
        calls.add(
            () ->
                payBack(paying.admin, order.number(), byUpi(total, upiId, UPI_REFERENCE), UUID.randomUUID().toString()));
      }

      List<Answer> answers = race(calls);

      List<Integer> won = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        if (answers.get(i).status() == 200) {
          won.add(i);
        }
      }
      assertThat(won).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("cash_paid_back_already");
              });
      assertThat(assertPaidBackOnce(order).paybacks())
          .singleElement()
          .asString()
          .contains(" UPI admin" + won.getFirst() + ".402@okaxis ");
    }
  }

  /**
   * R3: two presses that arrive while a payback of the same order holds it: both wait for the lock, and then read what
   * it recorded. The one with its key gets its answer, and the one with another key is told that it is recorded.
   */
  @Test
  void aPressWaitsForThePaybackThatIsBeingRecorded() throws Exception {
    Placed order = paying.owed(shopper);
    long total = paying.totalOf(order);
    UUID key = UUID.randomUUID();
    Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    Future<?> recording =
        threads.submit(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        status -> {
                          // As CashPaybacks records it: the order held, the payback, and the payment after it.
                          database.queryForObject(
                              "SELECT id FROM orders.orders WHERE id = ? FOR UPDATE", UUID.class, order.id().value());
                          database.update(
                              """
                              INSERT INTO orders.cash_paybacks (order_id, payback_key, amount_paise, way, upi_id,
                                                                reference, paid_back_by, paid_back_at)
                              VALUES (?, ?, ?, 'UPI', ?, ?, ?, ?)
                              """,
                              order.id().value(),
                              key,
                              total,
                              PayingBack.UPI_ID,
                              UPI_REFERENCE,
                              paying.admin.id(),
                              Timestamp.from(at));
                          database.update(
                              "UPDATE orders.orders SET payment_status = 'REFUNDED' WHERE id = ?", order.id().value());
                          held.countDown();
                          waitFor(finish);
                        }));
    assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();

    Future<Answer> same = threads.submit(() -> paying.byUpi(order, key));
    Future<Answer> other = threads.submit(() -> paying.byUpi(order, UUID.randomUUID()));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) >= 2 FROM pg_stat_activity
                     WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """,
                    Boolean.class));
    assertThat(same.isDone()).as("it waits for the payback").isFalse();
    assertThat(other.isDone()).isFalse();
    finish.countDown();
    recording.get(30, TimeUnit.SECONDS);

    Answer first = same.get(30, TimeUnit.SECONDS);
    assertPaidBack(first, order);
    assertThat(Instant.parse(JSON.readTree(first.body()).required("paidBackAt").asString()))
        .as("the record that it waited for")
        .isEqualTo(at);
    Answer second = other.get(30, TimeUnit.SECONDS);
    assertThat(second.status()).as(second.body()).isEqualTo(409);
    assertThat(second.code()).isEqualTo("cash_paid_back_already");
    assertThat(paying.factsOf(order).paybacks()).containsExactly(paying.upiPayback(order));
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One payback, the payment REFUNDED, one audit entry, one event of the email and one email. */
  private Facts assertPaidBackOnce(Placed order) {
    Facts facts = paying.factsOf(order);
    assertThat(facts.status()).isEqualTo("RETURNED");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.paybacks()).hasSize(1);
    assertThat(facts.audits()).isOne();
    assertThat(facts.emails()).isOne();
    assertThat(paying.cancelling.published("order.cash_paid_back_email", order)).isOne();
    return facts;
  }

  private <T> List<T> race(List<? extends Callable<? extends T>> calls) throws Exception {
    CyclicBarrier gate = new CyclicBarrier(calls.size());
    List<Future<? extends T>> running = new ArrayList<>();
    for (Callable<? extends T> call : calls) {
      running.add(
          threads.submit(
              () -> {
                gate.await();
                return call.call();
              }));
    }
    List<T> answers = new ArrayList<>();
    for (Future<? extends T> answer : running) {
      answers.add(answer.get(60, TimeUnit.SECONDS));
    }
    return answers;
  }

  private static void waitFor(CountDownLatch latch) {
    try {
      assertThat(latch.await(60, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(stopped);
    }
  }
}
