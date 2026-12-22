package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.OrderStatus.CANCELLED;
import static com.polluxkart.order.internal.OrderStatus.CONFIRMED;
import static com.polluxkart.order.internal.OrderStatus.PACKED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.OrderWalk.Trail;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Moves of one order at the same moment. Every race starts behind one gate and runs several rounds with a fresh order,
 * because one burst can pass by luck. The ids are those of the test plan.
 */
@IntegrationTest
@Import(SeenOrderEvents.class)
class OrderMoveRacesTest {

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @Autowired private OrderStates states;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private DataSource connections;

  private OrderWalk walk;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    walk = new OrderWalk(database, transactions, states);
    threads = Executors.newFixedThreadPool(10);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
  }

  /** What one mover of a race got: the move, or the code of its refusal. */
  private record Got(Moved moved, OrderErrorCode refusal) {}

  /** R1: an admin packs and the shopper cancels at the same moment. */
  @Test
  void packAndCancelAtOnceMakeExactlyOneMove() throws Exception {
    for (int round = 0; round < 10; round++) {
      Placed order = walk.placed(true);
      Trail before = walk.trailOf(order);

      List<Got> got = race(packAndCancel(order));

      assertExactlyOneWon(order, before, got);
    }
  }

  /** R2: the same, with the order's row held by the test until both moves wait for it. */
  @Test
  void packAndCancelThatBothWaitForTheRowMakeExactlyOneMove() throws Exception {
    for (int round = 0; round < 3; round++) {
      Placed order = walk.placed(true);
      Trail before = walk.trailOf(order);
      List<Future<Got>> running = new ArrayList<>();

      try (Connection holder = connections.getConnection()) {
        holder.setAutoCommit(false);
        try (PreparedStatement hold = holder.prepareStatement("SELECT 1 FROM orders.orders WHERE id = ? FOR UPDATE")) {
          hold.setObject(1, order.id().value());
          hold.executeQuery().close();
        }
        for (Move move : packAndCancel(order)) {
          running.add(threads.submit(() -> made(move)));
        }
        await().atMost(Duration.ofSeconds(20)).until(() -> waitingForARow() >= 2);
        holder.commit();
      }
      var got = new ArrayList<Got>();
      for (Future<Got> each : running) {
        got.add(each.get(30, TimeUnit.SECONDS));
      }

      assertExactlyOneWon(order, before, got);
    }
  }

  /** R3: one move sent twice at once, with one key. */
  @Test
  void oneMoveSentTwiceAtOnceIsMadeOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      Placed order = walk.placed(true);
      Trail before = walk.trailOf(order);
      Move packing = new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, UUID.randomUUID());

      List<Got> got = race(List.of(packing, packing));

      assertThat(got).allSatisfy(each -> assertThat(each.refusal()).isNull());
      assertThat(got.get(0).moved()).isEqualTo(got.get(1).moved());
      assertThat(walk.trailOf(order))
          .isEqualTo(OrderWalk.oneMore(before, "PACKED", "CONFIRMED PACKED ADMIN", "OrderPacked"));
    }
  }

  /** R4: ten admins pack one order at once, each with a key of their own. */
  @Test
  void tenAdminsPackOneOrderOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = walk.placed(true);
      Trail before = walk.trailOf(order);
      var moves = new ArrayList<Move>();
      for (int admin = 0; admin < 10; admin++) {
        moves.add(
            new Move(
                order.id(), CONFIRMED, PACKED, Mover.admin(new UserId(UUID.randomUUID())), null, UUID.randomUUID()));
      }

      List<Got> got = race(moves);

      assertThat(got.stream().filter(each -> each.moved() != null)).hasSize(1);
      assertThat(got.stream().map(Got::refusal).filter(code -> code != null))
          .hasSize(9)
          .containsOnly(OrderErrorCode.ORDER_STATUS_CHANGED);
      assertThat(walk.trailOf(order))
          .isEqualTo(OrderWalk.oneMore(before, "PACKED", "CONFIRMED PACKED ADMIN", "OrderPacked"));
    }
  }

  // Helpers.

  private List<Move> packAndCancel(Placed order) {
    return List.of(
        new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, UUID.randomUUID()),
        new Move(order.id(), CONFIRMED, CANCELLED, Mover.shopper(order.shopper()), null, UUID.randomUUID()));
  }

  /** Each move on a thread of its own, all let go by one gate once every thread is ready. */
  private List<Got> race(List<Move> moves) throws Exception {
    var ready = new CountDownLatch(moves.size());
    var gate = new CountDownLatch(1);
    var running = new ArrayList<Future<Got>>();
    for (Move move : moves) {
      running.add(
          threads.submit(
              () -> {
                ready.countDown();
                gate.await();
                return made(move);
              }));
    }
    assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
    gate.countDown();
    var got = new ArrayList<Got>();
    for (Future<Got> each : running) {
      got.add(each.get(30, TimeUnit.SECONDS));
    }
    return got;
  }

  private Got made(Move move) {
    try {
      return new Got(states.move(move), null);
    } catch (ServiceException refused) {
      return new Got(null, (OrderErrorCode) refused.errorCode());
    }
  }

  private void assertExactlyOneWon(Placed order, Trail before, List<Got> got) {
    List<Got> won = got.stream().filter(each -> each.moved() != null).toList();
    assertThat(won).hasSize(1);
    assertThat(got.stream().map(Got::refusal).filter(code -> code != null))
        .containsExactly(OrderErrorCode.ORDER_STATUS_CHANGED);
    Moved winner = won.get(0).moved();
    String mover = winner.to() == PACKED ? "ADMIN" : "SHOPPER";
    String event = winner.to() == PACKED ? "OrderPacked" : "OrderCancelled";
    assertThat(walk.trailOf(order))
        .isEqualTo(OrderWalk.oneMore(before, winner.to().name(), "CONFIRMED " + winner.to() + " " + mover, event));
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
}
