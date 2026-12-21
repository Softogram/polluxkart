package com.polluxkart.inventory.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.polluxkart.IntegrationTest;
import com.polluxkart.MovableClock;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationExpired;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.internal.persistence.LowStockLimits;
import com.polluxkart.inventory.internal.persistence.ReservationBook;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The sweeper, built by hand with a clock that the test moves, so that no test waits half an hour. It looks
 * at every reservation of the shared database, so each test begins days after the one before it, and a first
 * run gives back whatever earlier tests left active.
 */
@IntegrationTest
class ReservationExpiryTest {

  private static final Duration HOLD = Duration.ofMinutes(30);
  /** Written out, not taken from the job, so that a change of the grace period fails here. */
  private static final Duration GRACE = Duration.ofMinutes(15);
  private static final Duration HOLD_AND_GRACE = Duration.ofMinutes(45);
  private static final AtomicInteger TESTS = new AtomicInteger();

  @Autowired private ReservationBook reservationBook;
  @Autowired private StockBook stockBook;
  @Autowired private LowStockLimits limits;
  @Autowired private ApplicationEventPublisher shopEvents;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private JdbcTemplate database;

  private final MovableClock clock = new MovableClock();
  private final List<Object> published = new CopyOnWriteArrayList<>();
  private Reservations reservations;
  private ReservationExpiry sweeper;

  @BeforeEach
  void beginOnADayOfItsOwn() {
    // Years after every reservation that other tests made with the shop's own clock.
    clock.advance(Duration.ofDays(1000 + 10L * TESTS.incrementAndGet()));
    reservations = reservationsWith(published::add);
    sweeper = new ReservationExpiry(reservations, clock);
    sweeper.run();
    published.clear();
  }

  // Which reservations

  @Test
  void anActiveReservationPastItsHoldAndGraceIsGivenBack() {
    SkuId a = receive(10);
    SkuId b = receive(5);
    var order = new OrderId(UUID.randomUUID());
    Reservation held = reserve(order, line(a, 2), line(b, 1));
    clock.advance(HOLD_AND_GRACE.plusSeconds(1));

    assertThat(sweeper.run()).isEqualTo(1);

    assertThat(statusOf(held.id())).isEqualTo("RELEASED");
    assertThat(numbers(a)).isEqualTo("10 on hand, 0 held");
    assertThat(numbers(b)).isEqualTo("5 on hand, 0 held");
    assertThat(lastMovement(a)).isEqualTo("RELEASE 0 -2 for " + order.value());
    assertThat(lastMovement(b)).isEqualTo("RELEASE 0 -1 for " + order.value());
    assertThat(published).containsExactly(new ReservationExpired(held.id(), order, held.heldUntil()));
    // The order service, too late: the stock is no longer held.
    assertThat(reservations.commit(held.id()))
        .isEqualTo(new ReservationMove(MoveOutcome.NOT_ALLOWED, ReservationStatus.RELEASED));
  }

  @Test
  void theEndOfHoldAndGraceItselfIsNotPastIt() {
    SkuId sku = receive(5);
    Reservation held = reserve(new OrderId(UUID.randomUUID()), line(sku, 1));

    clock.advance(HOLD_AND_GRACE);
    assertThat(sweeper.run()).isZero();
    assertThat(statusOf(held.id())).isEqualTo("ACTIVE");

    clock.advance(Duration.ofNanos(1_000));
    assertThat(sweeper.run()).isEqualTo(1);
    assertThat(statusOf(held.id())).isEqualTo("RELEASED");
  }

  @Test
  void aReservationWithinItsGraceIsLeftAlone() {
    SkuId sku = receive(5);
    Reservation held = reserve(new OrderId(UUID.randomUUID()), line(sku, 2));
    clock.advance(HOLD.plus(GRACE).minusSeconds(1));

    assertThat(sweeper.run()).isZero();

    assertThat(statusOf(held.id())).isEqualTo("ACTIVE");
    assertThat(numbers(sku)).isEqualTo("5 on hand, 2 held");
    assertThat(published).isEmpty();
  }

  @Test
  void committedReleasedAndConsumedReservationsAreNeverTouched() {
    SkuId sku = receive(10);
    ReservationId committed = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
    reservations.commit(committed);
    ReservationId released = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
    reservations.release(released);
    ReservationId consumed = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
    reservations.commit(consumed);
    reservations.consume(consumed);
    long movements = movementsOf(sku);
    clock.advance(Duration.ofDays(1));

    assertThat(reservations.activeHeldUntilBefore(clock.instant(), 1000)).isEmpty();
    assertThat(sweeper.run()).isZero();

    assertThat(statusOf(committed)).isEqualTo("COMMITTED");
    assertThat(statusOf(released)).isEqualTo("RELEASED");
    assertThat(statusOf(consumed)).isEqualTo("CONSUMED");
    assertThat(numbers(sku)).isEqualTo("9 on hand, 1 held");
    assertThat(movementsOf(sku)).isEqualTo(movements);
    assertThat(published).isEmpty();
  }

  @Test
  void aSecondRunFindsNothingMore() {
    SkuId sku = receive(5);
    reserve(new OrderId(UUID.randomUUID()), line(sku, 2));
    clock.advance(HOLD_AND_GRACE.plusSeconds(1));
    assertThat(sweeper.run()).isEqualTo(1);
    long movements = movementsOf(sku);

    assertThat(sweeper.run()).isZero();

    assertThat(movementsOf(sku)).isEqualTo(movements);
    assertThat(published).hasSize(1);
  }

  @Test
  void oneRunGivesBackMoreThanAPage() {
    SkuId sku = receive(200);
    int many = 150;
    assertThat(many).as("more than a page").isGreaterThan(ReservationExpiry.PAGE);
    for (int i = 0; i < many; i++) {
      reserve(new OrderId(UUID.randomUUID()), line(sku, 1));
    }
    clock.advance(HOLD_AND_GRACE.plusSeconds(1));

    assertThat(sweeper.run()).isEqualTo(many);

    assertThat(numbers(sku)).isEqualTo("200 on hand, 0 held");
    assertThat(published).hasSize(many);
  }

  /**
   * The order service reserved, and the program died before it saved the order, so nobody will ever release
   * the stock. Here the "crash" is simply that nothing comes after the reservation.
   */
  @Test
  void stockOfAnOrderThatWasNeverSavedComesBack() {
    SkuId sku = receive(3);
    Reservation held = reserve(new OrderId(UUID.randomUUID()), line(sku, 3));
    assertThat(held.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).outOfStock()).containsExactly(sku);

    clock.advance(HOLD_AND_GRACE.plusMinutes(1));
    sweeper.run();

    assertThat(numbers(sku)).isEqualTo("3 on hand, 0 held");
    assertThat(reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).outcome())
        .isEqualTo(ReservationOutcome.RESERVED);
  }

  /** The sweeper's own look under the lock, which only a race reaches through the job. */
  @Test
  void expireGivesBackOnlyWhatIsStillActiveAndPastItsHold() {
    SkuId sku = receive(5);
    ReservationId waiting = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
    ReservationId committed = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
    reservations.commit(committed);
    var muchLater = clock.instant().plus(Duration.ofDays(1));

    assertThat(reservations.expire(waiting.value(), clock.instant())).isFalse();
    assertThat(reservations.expire(committed.value(), muchLater)).isFalse();
    assertThat(reservations.expire(UUID.randomUUID(), muchLater)).isFalse();

    assertThat(statusOf(waiting)).isEqualTo("ACTIVE");
    assertThat(statusOf(committed)).isEqualTo("COMMITTED");
    assertThat(numbers(sku)).isEqualTo("5 on hand, 2 held");
    assertThat(published).isEmpty();
    assertThat(reservations.activeHeldUntilBefore(muchLater, 1000)).containsExactly(waiting.value());
  }

  /** The look that picks them: never the end of a hold itself, and the longest waiting first. */
  @Test
  void theLookFindsTheOldestFirstAndNeverTheEndItself() {
    SkuId sku = receive(5);
    Reservation older = reserve(new OrderId(UUID.randomUUID()), line(sku, 1));
    clock.advance(Duration.ofMinutes(1));
    Reservation newer = reserve(new OrderId(UUID.randomUUID()), line(sku, 1));
    Instant muchLater = clock.instant().plus(Duration.ofDays(1));

    assertThat(reservations.activeHeldUntilBefore(older.heldUntil(), 10)).isEmpty();
    assertThat(reservations.activeHeldUntilBefore(older.heldUntil().plusNanos(1_000), 10))
        .containsExactly(older.id().value());
    assertThat(reservations.activeHeldUntilBefore(muchLater, 1)).containsExactly(older.id().value());
    assertThat(reservations.activeHeldUntilBefore(muchLater, 10))
        .containsExactly(older.id().value(), newer.id().value());
  }

  /** Only a later mistake could select reservations that cannot be given back; the run must still end. */
  @Test
  void aRunStopsWhenNothingOfAFullPageCouldBeGivenBack() {
    var page = new ArrayList<UUID>();
    for (int i = 0; i < ReservationExpiry.PAGE; i++) {
      page.add(UUID.randomUUID());
    }
    var neverGivesBack =
        new Reservations(
            reservationBook,
            stockBook,
            new StockMovements(stockBook, limits, shopEvents),
            clock,
            transactions,
            published::add) {
          @Override
          List<UUID> activeHeldUntilBefore(Instant before, int most) {
            return page;
          }

          @Override
          boolean expire(UUID reservation, Instant before) {
            return false;
          }
        };

    int released =
        assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> new ReservationExpiry(neverGivesBack, clock).run());

    assertThat(released).isZero();
  }

  // Races

  @Test
  void twoSweepersAtOnceGiveEachReservationBackOnce() throws Exception {
    var second = new ReservationExpiry(reservations, clock);
    for (int round = 0; round < 5; round++) {
      SkuId sku = receive(100);
      for (int i = 0; i < 20; i++) {
        reserve(new OrderId(UUID.randomUUID()), line(sku, 1));
      }
      published.clear();
      clock.advance(HOLD_AND_GRACE.plusSeconds(1));

      List<Integer> counts = atOnce(List.of(sweeper::run, second::run));

      assertThat(counts.get(0) + counts.get(1)).as("given back in round %d", round).isEqualTo(20);
      assertThat(published).hasSize(20).doesNotHaveDuplicates();
      assertThat(numbers(sku)).isEqualTo("100 on hand, 0 held");
      assertThat(movementsOf(sku, "RELEASE")).isEqualTo(20);
      clock.advance(Duration.ofDays(1));
    }
  }

  @Test
  void theSweeperAndACommitAtOnceLetExactlyOneWin() throws Exception {
    for (int round = 0; round < 10; round++) {
      SkuId sku = receive(5);
      ReservationId id = reserve(new OrderId(UUID.randomUUID()), line(sku, 1)).id();
      published.clear();
      clock.advance(HOLD_AND_GRACE.plusSeconds(1));
      var commit = new Object() {
        ReservationMove answer;
      };

      List<Integer> counts =
          atOnce(
              List.of(
                  sweeper::run,
                  () -> {
                    commit.answer = reservations.commit(id);
                    return 0;
                  }));

      if (counts.getFirst() == 1) {
        assertThat(commit.answer)
            .isEqualTo(new ReservationMove(MoveOutcome.NOT_ALLOWED, ReservationStatus.RELEASED));
        assertThat(statusOf(id)).isEqualTo("RELEASED");
        assertThat(numbers(sku)).isEqualTo("5 on hand, 0 held");
        assertThat(published).hasSize(1);
      } else {
        assertThat(counts.getFirst()).isZero();
        assertThat(commit.answer)
            .isEqualTo(new ReservationMove(MoveOutcome.DONE, ReservationStatus.COMMITTED));
        assertThat(statusOf(id)).isEqualTo("COMMITTED");
        assertThat(numbers(sku)).isEqualTo("5 on hand, 1 held");
        assertThat(published).isEmpty();
      }
      clock.advance(Duration.ofDays(1));
    }
  }

  @Test
  void theSweeperAndAReleaseAtOnceGiveTheUnitsBackOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      SkuId sku = receive(5);
      ReservationId id = reserve(new OrderId(UUID.randomUUID()), line(sku, 2)).id();
      published.clear();
      clock.advance(HOLD_AND_GRACE.plusSeconds(1));
      var release = new Object() {
        ReservationMove answer;
      };

      List<Integer> counts =
          atOnce(
              List.of(
                  sweeper::run,
                  () -> {
                    release.answer = reservations.release(id);
                    return 0;
                  }));

      assertThat(release.answer)
          .isEqualTo(new ReservationMove(MoveOutcome.DONE, ReservationStatus.RELEASED));
      assertThat(numbers(sku)).isEqualTo("5 on hand, 0 held");
      assertThat(movementsOf(sku, "RELEASE")).isEqualTo(1);
      assertThat(published).hasSize(counts.getFirst());
      clock.advance(Duration.ofDays(1));
    }
  }

  // Helpers

  private Reservations reservationsWith(ApplicationEventPublisher events) {
    return new Reservations(
        reservationBook,
        stockBook,
        new StockMovements(stockBook, limits, shopEvents),
        clock,
        transactions,
        events);
  }

  private Reservation reserve(OrderId order, ReserveStock.Line... lines) {
    Reservation held =
        reservations.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(lines), 30));
    return held;
  }

  private static ReserveStock.Line line(SkuId sku, int units) {
    return new ReserveStock.Line(sku, units);
  }

  private SkuId receive(int units) {
    var sku = new SkuId(UUID.randomUUID());
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, actor_id, idempotency_key)
        VALUES (?, 'RECEIPT', ?, gen_random_uuid(), gen_random_uuid())
        """,
        sku.value(),
        units);
    return sku;
  }

  private String numbers(SkuId sku) {
    return database.queryForObject(
        "SELECT on_hand || ' on hand, ' || reserved || ' held' FROM inventory.stock WHERE sku_id = ?",
        String.class,
        sku.value());
  }

  private String statusOf(ReservationId id) {
    return database.queryForObject(
        "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, id.value());
  }

  private String lastMovement(SkuId sku) {
    return database.queryForObject(
        """
        SELECT reason || ' ' || delta_on_hand || ' ' || delta_reserved || ' for ' || order_id
          FROM inventory.stock_movements WHERE sku_id = ? ORDER BY id DESC LIMIT 1
        """,
        String.class,
        sku.value());
  }

  private long movementsOf(SkuId sku) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_movements WHERE sku_id = ?", Long.class, sku.value());
  }

  private long movementsOf(SkuId sku, String reason) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_movements WHERE sku_id = ? AND reason = ?",
        Long.class,
        sku.value(),
        reason);
  }

  /** Starts each behind one gate, so that they really run at the same moment. */
  private static List<Integer> atOnce(List<Callable<Integer>> work) throws Exception {
    var gate = new CountDownLatch(1);
    var results = new ArrayList<Integer>();
    try (var threads = Executors.newFixedThreadPool(work.size())) {
      var running = new ArrayList<Future<Integer>>();
      for (Callable<Integer> one : work) {
        running.add(
            threads.submit(
                () -> {
                  gate.await();
                  return one.call();
                }));
      }
      gate.countDown();
      for (Future<Integer> result : running) {
        results.add(result.get());
      }
    }
    return results;
  }
}
