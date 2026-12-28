package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Accepting.assertAccepted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Accepting.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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

/**
 * Admins who accept one return at the same moment, or accept it while another declines it or records its cash (#401):
 * one move, one record of what came back, one credit note, one return of the units, each refund once and one email,
 * whatever arrives, and never a returned order in cash that owes nothing. Every race starts behind one gate and runs
 * several rounds. The ids are those of docs/design/test/issue-401-accept-returns.md.
 */
@IntegrationTest
class ReturnAcceptRacesTest {

  private static final int AT_ONCE = 10;

  private static final String WHY_NOT = "The seal is broken and the screen has a deep scratch.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Accepting accepting;
  private Shopper shopper;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    accepting = new Accepting(shop, people, port);
    shopper = accepting.cancelling.shopper();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    accepting.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * R1: a page that sends one press ten times at once, with one key, accepts the return once, and every answer is the
   * first. Paid online, so that its refund is once too.
   */
  @Test
  void tenRequestsWithOneKeyAcceptOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Paid paid = accepting.askedAndPaid(shopper);
      Placed order = paid.order();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> accepting.accept(order, List.of(1), null, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertAccepted(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      Facts facts = assertAcceptedOnce(order);
      assertThat(facts.refunds()).singleElement().asString().endsWith(" PROCESSED RETURNED");
      assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    }
  }

  /** R2: ten pages at once, each with its own key: one accepts the return, and nine are told that it moved. */
  @Test
  void tenRequestsWithTenKeysAcceptOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedInCashCollected(shopper);
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        // Every second page wrote off the unit: the one that wins is the one whose check is kept.
        boolean writesOff = i % 2 == 1;
        calls.add(
            () ->
                accepting.accept(
                    order, List.of(writesOff ? 0 : 1), writesOff ? "Its screen is cracked." : null, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("order_status_changed");
              });
      Facts facts = assertAcceptedOnce(order);
      assertThat(facts.unitsBack()).hasSize(facts.checked().equals(List.of("1 1")) ? 1 : 0);
      assertThat(facts.payment()).isEqualTo("REFUND_PENDING");
    }
  }

  /**
   * R3: "accept" and "decline" pressed for one return at the same moment: exactly one of the two is made, the other is
   * told that the order moved, and only the winner's email is written.
   */
  @Test
  void anAcceptAndADeclineAtOnceMakeExactlyOne() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedAndPaid(shopper).order();

      List<Answer> answers =
          race(
              List.of(
                  () -> accepting.accept(order, List.of(1), null, UUID.randomUUID()),
                  () -> accepting.returning.decline(order, WHY_NOT, UUID.randomUUID())));

      Answer accepted = answers.get(0);
      Answer declined = answers.get(1);
      assertThat(accepted.status() == 200 ^ declined.status() == 200).as("exactly one").isTrue();
      Answer lost = accepted.status() == 200 ? declined : accepted;
      assertThat(lost.status()).as(lost.body()).isEqualTo(409);
      assertThat(lost.code()).isEqualTo("order_status_changed");
      Returning.Facts returns;
      if (accepted.status() == 200) {
        assertAccepted(accepted, order);
        assertAcceptedOnce(order);
        returns = accepting.returning.factsOf(order);
        assertThat(returns.declinedEmails()).isZero();
      } else {
        Returning.assertDeclined(declined, order);
        Facts facts = accepting.factsOf(order);
        assertThat(facts.status()).isEqualTo("DELIVERED");
        assertThat(facts.payment()).isEqualTo("CAPTURED");
        assertThat(facts.creditNotes()).isEmpty();
        assertThat(facts.stock()).isEqualTo("CONSUMED");
        assertThat(facts.checked()).isEmpty();
        assertThat(facts.refunds()).isEmpty();
        assertThat(facts.emails()).isZero();
        returns = accepting.returning.factsOf(order);
        assertThat(returns.declinedEmails()).isOne();
      }
      assertThat(returns.askedEmails()).isOne();
    }
  }

  /**
   * R4: "accept" of an order in cash whose cash is not recorded, and "Record the cash", pressed at the same moment: the
   * cash is recorded each time, and the accept either came after it and went on, or came first and was refused. Never
   * a returned order whose cash is not owed.
   */
  @Test
  void anAcceptAndTheRecordOfItsCashAtOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedInCash(shopper);

      List<Answer> answers =
          race(
              List.of(
                  () -> accepting.accept(order, List.of(1), null, UUID.randomUUID()),
                  () -> accepting.delivering.recordCash(order, UUID.randomUUID())));

      Answer accepted = answers.get(0);
      Delivering.assertCollected(answers.get(1), order);
      Facts facts = accepting.factsOf(order);
      if (accepted.status() == 200) {
        assertAccepted(accepted, order);
        assertThat(facts.status()).isEqualTo("RETURNED");
        assertThat(facts.payment()).isEqualTo("REFUND_PENDING");
        assertAcceptedOnce(order);
      } else {
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(409);
        assertThat(accepted.code()).isEqualTo("cash_not_recorded");
        assertThat(facts.status()).isEqualTo("RETURN_REQUESTED");
        assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
        assertThat(facts.checked()).isEmpty();
        assertThat(facts.emails()).isZero();
      }
    }
  }

  /**
   * R5: an accept of an order in cash that arrives while "Record the cash" holds the order: it waits for the lock, and
   * then reads the cash that was recorded, and goes on.
   */
  @Test
  void anAcceptWaitsForTheCashThatIsBeingRecorded() throws Exception {
    Placed order = accepting.askedInCash(shopper);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    Future<?> recording =
        threads.submit(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        status -> {
                          // As CashCollections records it: the order held, the record, and the payment after it.
                          database.queryForObject(
                              "SELECT id FROM orders.orders WHERE id = ? FOR UPDATE", UUID.class, order.id().value());
                          database.update(
                              """
                              INSERT INTO orders.cash_collections (order_id, collection_key, collected_by, collected_at)
                              VALUES (?, gen_random_uuid(), ?, ?)
                              """,
                              order.id().value(),
                              accepting.admin.id(),
                              Timestamp.from(Instant.now()));
                          database.update(
                              "UPDATE orders.orders SET payment_status = 'COD_COLLECTED' WHERE id = ?",
                              order.id().value());
                          held.countDown();
                          waitFor(finish);
                        }));
    assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();

    Future<Answer> accept = threads.submit(() -> accepting.accept(order, List.of(1), null, UUID.randomUUID()));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    "SELECT count(*) > 0 FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'",
                    Boolean.class));
    assertThat(accept.isDone()).as("it waits for the record of the cash").isFalse();
    finish.countDown();
    recording.get(30, TimeUnit.SECONDS);

    assertAccepted(accept.get(30, TimeUnit.SECONDS), order);
    Facts facts = assertAcceptedOnce(order);
    assertThat(facts.payment()).isEqualTo("REFUND_PENDING");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One move, one record of what came back, one credit note, one return of the units, one email. */
  private Facts assertAcceptedOnce(Placed order) {
    Facts facts = accepting.factsOf(order);
    assertThat(facts.status()).isEqualTo("RETURNED");
    assertThat(facts.moves()).last().isEqualTo("RETURN_REQUESTED RETURNED ADMIN");
    assertThat(facts.moves()).filteredOn(move -> move.endsWith(" RETURNED ADMIN")).hasSize(1);
    assertThat(facts.parcels()).containsExactly("DELIVERED true false");
    assertThat(facts.creditNotes()).containsExactly("RETURNED");
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.checked()).hasSize(1);
    assertThat(facts.unitsBack()).hasSizeLessThanOrEqualTo(1);
    assertThat(facts.emails()).isOne();
    for (String listener :
        List.of(
            "order.credit_returned_order",
            "order.restock_returned_order",
            "order.refund_returned_order",
            "order.order_returned_email")) {
      assertThat(accepting.cancelling.published(listener, order)).as(listener).isOne();
    }
    if (facts.payment().equals("REFUND_PENDING")) {
      assertThat(facts.refunds()).as("cash goes back by hand (#402)").isEmpty();
    }
    return facts;
  }

  private static void waitFor(CountDownLatch latch) {
    try {
      assertThat(latch.await(60, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(stopped);
    }
  }

  /** Each call starts behind one gate, and every answer comes back in the order of the calls. */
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
}
