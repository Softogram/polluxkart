package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertCollected;
import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Shipping.append;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Delivering.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Admins who mark one order delivered, or record its cash, at the same moment (#150): one move, one parcel marked, one
 * email, and one record of the cash, whatever arrives. Every race starts behind one gate and runs several rounds. The
 * ids are those of docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
@IntegrationTest
class DeliveredRacesTest {

  private static final int AT_ONCE = 10;

  private static final List<String> SHIPPED =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private DataSource connections;

  private Delivering delivering;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    delivering = new Delivering(shop, people, port);
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    delivering.tidyUp();
  }

  /** R1: a page that sends one delivery ten times at once, with one key, delivers once and is answered alike. */
  @Test
  void tenRequestsWithOneKeyDeliverOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = delivering.shippedInCash();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> delivering.deliver(order, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertDelivered(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertDeliveredOnce(order);
    }
  }

  /** R2: ten pages at once, each with its own key: one delivers, and nine are told that the order moved. */
  @Test
  void tenRequestsWithTenKeysDeliverOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = delivering.shippedInCash();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> delivering.deliver(order, UUID.randomUUID()));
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
      assertDeliveredOnce(order);
    }
  }

  /** R3: one record of the cash sent ten times at once, with one key: one record, one audit entry, one answer. */
  @Test
  void tenRecordsWithOneKeyRecordTheCashOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = delivering.deliveredInCash();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> delivering.recordCash(order, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertCollected(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertCollectedOnce(order);
    }
  }

  /** R4: ten pages at once, each with its own key: one records the cash, and nine are told it is recorded. */
  @Test
  void tenRecordsWithTenKeysRecordTheCashOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = delivering.deliveredInCash();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> delivering.recordCash(order, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("cash_collected_already");
              });
      assertCollectedOnce(order);
    }
  }

  /**
   * R5: a delivery and a record of the cash of one shipped order at once. The order is always delivered, and its cash
   * is recorded only once it was: never for an order that is still shipped.
   */
  @Test
  void aDeliveryAndARecordOfTheCashAtOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      Placed order = delivering.shippedInCash();

      List<Answer> answers =
          race(
              List.of(
                  () -> delivering.deliver(order, UUID.randomUUID()),
                  () -> delivering.recordCash(order, UUID.randomUUID())));

      assertDelivered(answers.get(0), order);
      Answer cash = answers.get(1);
      Facts facts = delivering.factsOf(order);
      assertThat(facts.status()).isEqualTo("DELIVERED");
      assertThat(facts.moves()).isEqualTo(append(SHIPPED, "SHIPPED DELIVERED ADMIN"));
      if (cash.status() == 200) {
        assertCollected(cash, order);
        assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
        assertThat(facts.collections()).hasSize(1);
      } else {
        assertThat(cash.status()).as(cash.body()).isEqualTo(409);
        assertThat(cash.code()).isEqualTo("order_not_delivered");
        assertThat(facts.payment()).isEqualTo("COD_PENDING");
        assertThat(facts.collections()).isEmpty();
      }
    }
  }

  /**
   * R6: the record of the cash waits for the order's row while another transaction holds it, and then reads what the
   * other did: here the order was delivered meanwhile, so its cash is recorded.
   */
  @Test
  void aRecordThatWaitsForTheRowReadsWhatTheOtherDid() throws Exception {
    Placed order = delivering.shippedInCash();
    Future<Answer> waiting;

    try (Connection holder = connections.getConnection()) {
      holder.setAutoCommit(false);
      try (PreparedStatement hold = holder.prepareStatement("SELECT 1 FROM orders.orders WHERE id = ? FOR UPDATE")) {
        hold.setObject(1, order.id().value());
        hold.executeQuery().close();
      }
      waiting = threads.submit(() -> delivering.recordCash(order, UUID.randomUUID()));
      await().atMost(Duration.ofSeconds(20)).until(() -> waitingForARow() >= 1);
      assertThat(waiting.isDone()).isFalse();
      // The holder delivers the order as the move does, by a row of its history, and lets go of the row.
      try (PreparedStatement deliver =
          holder.prepareStatement(
              """
              INSERT INTO orders.order_status_history
                  (order_id, from_status, to_status, actor, actor_id, move_key, at, delivered_on)
              VALUES (?, 'SHIPPED', 'DELIVERED', 'ADMIN', ?, ?, clock_timestamp(),
                      (clock_timestamp() AT TIME ZONE 'Asia/Kolkata')::date)
              """)) {
        deliver.setObject(1, order.id().value());
        deliver.setObject(2, delivering.admin.id());
        deliver.setObject(3, UUID.randomUUID());
        deliver.executeUpdate();
      }
      holder.commit();
    }

    assertCollected(waiting.get(30, TimeUnit.SECONDS), order);
    Facts facts = delivering.factsOf(order);
    assertThat(facts.status()).isEqualTo("DELIVERED");
    assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
    assertThat(facts.collections()).hasSize(1);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One move, one parcel marked, one email. */
  private void assertDeliveredOnce(Placed order) {
    Facts facts = delivering.factsOf(order);
    assertThat(facts.status()).isEqualTo("DELIVERED");
    assertThat(facts.moves()).isEqualTo(append(SHIPPED, "SHIPPED DELIVERED ADMIN"));
    assertThat(facts.parcels()).singleElement().asString().startsWith("DELIVERED ");
    assertThat(delivering.parcelDeliveredAtOf(order)).isEqualTo(delivering.deliveredAtOf(order));
    assertThat(facts.emails()).isOne();
    assertThat(delivering.cancelling.published("order.parcel_delivered", order)).isOne();
    assertThat(delivering.cancelling.published("order.order_delivered_email", order)).isOne();
  }

  /** One record, one payment status, one audit entry. */
  private void assertCollectedOnce(Placed order) {
    Facts facts = delivering.factsOf(order);
    assertThat(facts.status()).isEqualTo("DELIVERED");
    assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
    assertThat(facts.collections()).hasSize(1);
    assertThat(facts.cashEntries()).isOne();
  }

  /** Requests of the shop that wait for a row that another transaction holds. */
  private int waitingForARow() {
    return database.queryForObject(
        """
        SELECT count(*) FROM pg_stat_activity
         WHERE datname = current_database() AND wait_event_type = 'Lock' AND query LIKE '%FROM orders.orders%FOR UPDATE%'
        """,
        Integer.class);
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
