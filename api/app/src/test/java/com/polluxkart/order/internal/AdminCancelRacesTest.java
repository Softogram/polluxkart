package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancelAsAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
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
 * An admin's cancel at the same moment as another request (#153). Every race starts behind one gate and runs several
 * rounds with a fresh order, because one burst can pass by luck. The ids are those of
 * docs/design/test/issue-153-admin-cancels-with-refund.md.
 */
@IntegrationTest
class AdminCancelRacesTest {

  private static final int AT_ONCE = 10;

  private static final String NOTE = "Checked by a race.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private DataSource connections;

  private Cancelling cancelling;
  private Person admin;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    cancelling = new Cancelling(shop, people, port);
    admin = people.admin(port);
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    cancelling.tidyUp();
  }

  /** R1: a page that sends one cancel ten times at once, with one key, cancels once and is answered alike. */
  @Test
  void tenRequestsWithOneKeyCancelOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Paid paid = cancelling.paid(cancelling.shopper());
      Placed order = paid.order();
      int held = cancelling.held();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> cancel(order, "CONFIRMED", key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertCancelled(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertOneCancel(paid, held);
    }
  }

  /** R2: ten pages at once, each with its own key: one cancels, and nine are told that the order changed. */
  @Test
  void tenRequestsWithTenKeysCancelOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Paid paid = cancelling.paid(cancelling.shopper());
      Placed order = paid.order();
      int held = cancelling.held();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> cancel(order, "CONFIRMED", UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(answer -> Paying.assertRefused(answer, 409, "order_status_changed"));
      assertOneCancel(paid, held);
    }
  }

  /**
   * R3: an admin cancels a packed order while another ships it (#149): exactly one of the two happens. A cancelled
   * order gets its money back once and has no invoice and no parcel; a shipped one keeps its money, and has one invoice
   * and one parcel, and its unit is sold.
   */
  @Test
  void aCancelAndAShipAtOnceMakeExactlyOneMove() throws Exception {
    Shipping shipping = new Shipping(shop, cancelling, admin);
    String courier = shipping.courier();
    try {
      for (int round = 0; round < 10; round++) {
        Paid paid = cancelling.paid(cancelling.shopper());
        Placed order = paid.order();
        cancelling.pack(order);
        cancelling.factsOf(order);
        int held = cancelling.held();
        String number = "AWB-R3-" + round;

        List<Answer> got =
            race(
                List.of(
                    () -> cancel(order, "PACKED", UUID.randomUUID()),
                    () -> shipping.ship(order, courier, number, UUID.randomUUID())));

        Answer cancel = got.get(0);
        Answer ship = got.get(1);
        Facts facts = cancelling.factsOf(order);
        Shipping.Facts shipped = shipping.factsOf(order);
        List<String> before =
            List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED PACKED ADMIN");
        if (cancel.status() == 200) {
          Paying.assertRefused(ship, 409, "order_status_changed");
          assertThat(facts.status()).isEqualTo("CANCELLED");
          assertThat(facts.payment()).isEqualTo("REFUNDED");
          assertThat(facts.stock()).isEqualTo("RELEASED");
          assertThat(facts.moves()).isEqualTo(append(before, "PACKED CANCELLED ADMIN"));
          assertThat(facts.refunds()).hasSize(1);
          assertThat(facts.emails()).isOne();
          assertThat(shipped.invoices()).as("a cancelled order has no invoice").isEmpty();
          assertThat(shipped.shipments()).isEmpty();
          assertThat(shipped.requests()).isEmpty();
          assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
          assertThat(cancelling.held()).isEqualTo(held - 1);
        } else {
          assertThat(cancel.status()).as(cancel.body()).isEqualTo(409);
          assertThat(cancel.code()).isIn("order_being_shipped", "order_status_changed");
          Shipping.assertShipped(ship, order);
          assertThat(facts.status()).isEqualTo("SHIPPED");
          assertThat(facts.payment()).isEqualTo("CAPTURED");
          assertThat(facts.stock()).as("a shipped order's unit is sold").isEqualTo("CONSUMED");
          assertThat(facts.moves()).isEqualTo(append(before, "PACKED SHIPPED ADMIN"));
          assertThat(facts.refunds()).isEmpty();
          assertThat(facts.emails()).isZero();
          assertThat(shipped.invoices()).hasSize(1);
          assertThat(shipped.shipments()).containsExactly(courier + " " + number);
          assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
          assertThat(cancelling.held()).isEqualTo(held - 1);
        }
      }
    } finally {
      TaxSettingsPage.asANewShopHasThem(database);
    }
  }

  /**
   * R4: the cancel waits for the order's row while another transaction holds it, and then reads what the other did:
   * here the order was packed meanwhile, so the cancel from the status that the page showed is refused.
   */
  @Test
  void aCancelThatWaitsForTheRowReadsWhatTheOtherDid() throws Exception {
    Placed order = cancelling.inCash(cancelling.shopper());
    Facts confirmed = cancelling.factsOf(order);
    Future<Answer> waiting;

    try (Connection holder = connections.getConnection()) {
      holder.setAutoCommit(false);
      try (PreparedStatement hold = holder.prepareStatement("SELECT 1 FROM orders.orders WHERE id = ? FOR UPDATE")) {
        hold.setObject(1, order.id().value());
        hold.executeQuery().close();
      }
      waiting = threads.submit(() -> cancel(order, "CONFIRMED", UUID.randomUUID()));
      await().atMost(Duration.ofSeconds(20)).until(() -> waitingForARow() >= 1);
      assertThat(waiting.isDone()).isFalse();
      // The holder packs the order as the move does, by a row of its history, and lets go of the row.
      try (PreparedStatement pack =
          holder.prepareStatement(
              """
              INSERT INTO orders.order_status_history
                  (order_id, from_status, to_status, actor, actor_id, move_key, at)
              VALUES (?, 'CONFIRMED', 'PACKED', 'ADMIN', ?, ?, clock_timestamp())
              """)) {
        pack.setObject(1, order.id().value());
        pack.setObject(2, Cancelling.ADMIN.value());
        pack.setObject(3, UUID.randomUUID());
        pack.executeUpdate();
      }
      holder.commit();
    }

    Paying.assertRefused(waiting.get(30, TimeUnit.SECONDS), 409, "order_status_changed");
    Facts facts = cancelling.factsOf(order);
    assertThat(facts.status()).isEqualTo("PACKED");
    assertThat(facts.stock()).isEqualTo(confirmed.stock()).isEqualTo("COMMITTED");
    assertThat(facts.emails()).isZero();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private Answer cancel(Placed order, String from, UUID key) {
    return cancelAsAdmin(admin, order.number(), from, "OUT_OF_STOCK", NOTE, key.toString());
  }

  /** One cancel, one release, one refund, one email. */
  private void assertOneCancel(Paid paid, int held) {
    Placed order = paid.order();
    long total =
        database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED ADMIN"),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(cancelling.held()).as("the unit went back once").isEqualTo(held - 1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).as("Razorpay was asked once").hasSize(1);
    assertThat(cancelling.published("order.refund_cancelled_order", order)).isOne();
    assertThat(cancelling.published("order.release_cancelled_order", order)).isOne();
    assertThat(cancelling.published("order.order_cancelled_email", order)).isOne();
  }

  private static List<String> append(List<String> moves, String last) {
    List<String> all = new ArrayList<>(moves);
    all.add(last);
    return all;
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
