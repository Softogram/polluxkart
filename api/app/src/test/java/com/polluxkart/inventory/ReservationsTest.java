package com.polluxkart.inventory;

import static com.polluxkart.inventory.Storeroom.forANewOrder;
import static com.polluxkart.inventory.Storeroom.line;
import static com.polluxkart.inventory.Storeroom.ruleOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.inventory.internal.LockOrder;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holding stock for orders through the interface that the order service will call, over a real database with
 * the rights of the running shop. Each test takes versions and orders of its own.
 */
@IntegrationTest
class ReservationsTest {

  private static final Duration HOLD = Duration.ofMinutes(30);

  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Storeroom room;

  @BeforeEach
  void open() {
    room = new Storeroom(database, inventory);
  }

  // Reserving

  @Test
  void aReservationHoldsUnitsForItsOrder() {
    SkuId sku = room.with(10);
    ReserveStock command = forANewOrder(line(sku, 2));
    Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);

    Reservation held = inventory.reserve(command);

    assertThat(held.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(held.outOfStock()).isEmpty();
    assertThat(held.heldUntil()).isBetween(before.plus(HOLD), Instant.now().plus(HOLD));
    assertThat(room.numbers(sku)).isEqualTo("10 on hand, 2 held");
    assertThat(room.history(sku)).containsExactly("RECEIPT 10 0 then 10 0", "RESERVE 0 2 then 10 2");
    assertThat(room.ordersInHistory(sku)).containsExactly(command.order().value());
    Map<String, Object> row =
        database.queryForMap(
            "SELECT * FROM inventory.stock_reservations WHERE id = ?", held.id().value());
    assertThat(row)
        .containsEntry("status", "ACTIVE")
        .containsEntry("order_id", command.order().value())
        .containsEntry("idempotency_key", command.idempotencyKey())
        .containsEntry("hold_minutes", 30);
    assertThat(((Timestamp) row.get("held_until")).toInstant()).isEqualTo(held.heldUntil());
    assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(held.heldUntil().minus(HOLD));
    assertThat(
            database.queryForList(
                "SELECT sku_id, quantity FROM inventory.stock_reservation_lines WHERE reservation_id = ?",
                held.id().value()))
        .containsExactly(Map.of("sku_id", sku.value(), "quantity", 2));
    room.assertAddsUp(sku);
  }

  @Test
  void aReservationOfThreeVersionsHoldsEachInLockOrder() {
    SkuId a = room.withFirstBit(true, 5);
    SkuId b = room.withFirstBit(false, 5);
    SkuId c = room.withFirstBit(true, 5);
    ReserveStock command = forANewOrder(line(c, 1), line(a, 2), line(b, 3));

    assertThat(inventory.reserve(command).outcome()).isEqualTo(ReservationOutcome.RESERVED);

    assertThat(room.numbers(a)).isEqualTo("5 on hand, 2 held");
    assertThat(room.numbers(b)).isEqualTo("5 on hand, 3 held");
    assertThat(room.numbers(c)).isEqualTo("5 on hand, 1 held");
    // The ids of the movements grow in the order in which the database took the stock rows.
    assertThat(
            database.queryForList(
                "SELECT sku_id FROM inventory.stock_movements WHERE order_id = ? ORDER BY id",
                UUID.class,
                command.order().value()))
        .containsExactlyElementsOf(sortedByPostgresql(List.of(a, b, c)));
  }

  @Test
  void oneVersionWithTooFewHoldsNoLineAtAll() {
    // The short one comes last in lock order, so the two before it are held when it is refused.
    List<UUID> three =
        sortedByPostgresql(
            List.of(
                new SkuId(UUID.randomUUID()),
                new SkuId(UUID.randomUUID()),
                new SkuId(UUID.randomUUID())));
    SkuId first = new SkuId(three.get(0));
    SkuId second = new SkuId(three.get(1));
    SkuId last = new SkuId(three.get(2));
    room.receive(first, 5);
    room.receive(second, 5);
    room.receive(last, 1);
    ReserveStock command = forANewOrder(line(second, 2), line(last, 2), line(first, 2));

    Reservation refused = inventory.reserve(command);

    assertThat(refused.outcome()).isEqualTo(ReservationOutcome.OUT_OF_STOCK);
    assertThat(refused.outOfStock()).containsExactly(last);
    assertThat(refused.id()).isNull();
    assertThat(refused.heldUntil()).isNull();
    for (SkuId sku : List.of(first, second)) {
      assertThat(room.numbers(sku)).isEqualTo("5 on hand, 0 held");
      assertThat(room.history(sku)).hasSize(1);
      assertThat(room.reservationsOf(sku)).isZero();
    }
    assertThat(room.numbers(last)).isEqualTo("1 on hand, 0 held");
    assertThat(room.reservationsOfOrder(command.order())).isZero();
  }

  @Test
  void eachVersionWithTooFewIsNamedInTheOrderAsked() {
    SkuId few = room.with(1);
    SkuId enough = room.with(5);
    SkuId never = new SkuId(UUID.randomUUID());

    Reservation refused = room.reserve(line(few, 2), line(enough, 1), line(never, 1));

    assertThat(refused.outcome()).isEqualTo(ReservationOutcome.OUT_OF_STOCK);
    assertThat(refused.outOfStock()).containsExactly(few, never);
    assertThat(room.numbers(enough)).isEqualTo("5 on hand, 0 held");
    assertThat(room.numbers(never)).isEqualTo("no row");
  }

  @Test
  void unitsHeldForOneOrderAreNotFreeForTheNext() {
    SkuId sku = room.with(5);
    assertThat(room.reserve(line(sku, 4)).outcome()).isEqualTo(ReservationOutcome.RESERVED);

    assertThat(room.reserve(line(sku, 2)).outOfStock()).containsExactly(sku);
    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 4 held");

    assertThat(room.reserve(line(sku, 1)).outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 5 held");
    room.assertAddsUp(sku);
  }

  @Test
  void theSameRequestTwiceHoldsOnce() {
    SkuId a = room.with(10);
    SkuId b = room.with(10);
    ReserveStock command = forANewOrder(line(a, 3), line(b, 1));
    ReserveStock linesTheOtherWayRound =
        new ReserveStock(
            command.idempotencyKey(), command.order(), command.lines().reversed(), 30);

    Reservation first = inventory.reserve(command);
    Reservation second = inventory.reserve(command);
    Reservation third = inventory.reserve(linesTheOtherWayRound);

    assertThat(first.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(second).isEqualTo(first);
    assertThat(third).isEqualTo(first);
    assertThat(room.numbers(a)).isEqualTo("10 on hand, 3 held");
    assertThat(room.numbers(b)).isEqualTo("10 on hand, 1 held");
    assertThat(room.history(a)).hasSize(2);
    assertThat(room.reservationsOfOrder(command.order())).isEqualTo(1);
  }

  @Test
  void aKeyThatComesWithAnotherRequestIsRefused() {
    SkuId a = room.with(10);
    SkuId b = room.with(10);
    ReserveStock command = forANewOrder(line(a, 2));
    UUID key = command.idempotencyKey();
    OrderId order = command.order();
    Reservation first = inventory.reserve(command);

    List<ReserveStock> others =
        List.of(
            new ReserveStock(key, new OrderId(UUID.randomUUID()), List.of(line(a, 2)), 30),
            new ReserveStock(key, order, List.of(line(a, 3)), 30),
            new ReserveStock(key, order, List.of(line(b, 2)), 30),
            new ReserveStock(key, order, List.of(line(a, 2), line(b, 1)), 30),
            new ReserveStock(key, order, List.of(line(a, 2)), 31));
    for (ReserveStock other : others) {
      assertRefused(() -> inventory.reserve(other), "idempotency_key_reused");
    }

    assertThat(room.numbers(a)).isEqualTo("10 on hand, 2 held");
    assertThat(room.numbers(b)).isEqualTo("10 on hand, 0 held");
    assertThat(inventory.reserve(command)).isEqualTo(first);
  }

  @Test
  void aKeyWhoseReservationWasReleasedHoldsNothing() {
    SkuId sku = room.with(4);
    ReserveStock command = forANewOrder(line(sku, 2));
    Reservation first = inventory.reserve(command);
    inventory.release(first.id());

    Reservation again = inventory.reserve(command);

    assertThat(again.outcome()).isEqualTo(ReservationOutcome.RELEASED);
    assertThat(again.id()).isEqualTo(first.id());
    assertThat(again.heldUntil()).isEqualTo(first.heldUntil());
    assertThat(room.numbers(sku)).isEqualTo("4 on hand, 0 held");
    assertThat(room.history(sku)).hasSize(3);
  }

  @Test
  void aRefusedKeyMayTryAgainWhenUnitsArrived() {
    SkuId sku = room.with(1);
    ReserveStock command = forANewOrder(line(sku, 3));
    assertThat(inventory.reserve(command).outcome()).isEqualTo(ReservationOutcome.OUT_OF_STOCK);

    room.receive(sku, 5);
    Reservation held = inventory.reserve(command);

    assertThat(held.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(inventory.reserve(command)).isEqualTo(held);
    assertThat(room.numbers(sku)).isEqualTo("6 on hand, 3 held");
    assertThat(room.reservationsOfOrder(command.order())).isEqualTo(1);
  }

  @Test
  void anOrderHoldsStockWithOneReservationAtATime() {
    SkuId sku = room.with(10);
    var order = new OrderId(UUID.randomUUID());
    Reservation first =
        inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 1)), 30));

    assertRefused(
        () -> inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 1)), 30)),
        "order_holds_stock");
    inventory.commit(first.id());
    assertRefused(
        () -> inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 1)), 30)),
        "order_holds_stock");
    assertThat(room.numbers(sku)).isEqualTo("10 on hand, 1 held");

    // A payment that came late, after the order was cancelled and its stock released.
    inventory.release(first.id());
    Reservation again =
        inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 2)), 30));

    assertThat(again.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(room.numbers(sku)).isEqualTo("10 on hand, 2 held");
    assertThat(room.reservationsOfOrder(order)).isEqualTo(2);
    room.assertAddsUp(sku);
  }

  /**
   * S1 of #403: a consumed reservation holds no stock, so the order of a parcel that left may hold the units of its
   * replacement, once, while no other reservation of it holds any.
   */
  @Test
  void anOrderWhoseParcelLeftHoldsStockOnceMoreForItsReplacement() {
    SkuId sku = room.with(10);
    var order = new OrderId(UUID.randomUUID());
    Reservation sold = inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 2)), 30));
    inventory.commit(sold.id());
    inventory.consume(sold.id());
    assertThat(room.numbers(sku)).isEqualTo("8 on hand, 0 held");

    Reservation replacement =
        inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 2)), 30));

    assertThat(replacement.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(room.numbers(sku)).isEqualTo("8 on hand, 2 held");
    assertRefused(
        () -> inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 1)), 30)),
        "order_holds_stock");
    inventory.commit(replacement.id());
    assertRefused(
        () -> inventory.reserve(new ReserveStock(UUID.randomUUID(), order, List.of(line(sku, 1)), 30)),
        "order_holds_stock");

    // The returned units come back to the first reservation, and the replacement's stay held.
    assertThat(inventory.takeBack(sold.id(), List.of(new UnitsBack(sku, 1))).outcome()).isEqualTo(MoveOutcome.DONE);
    assertThat(room.numbers(sku)).isEqualTo("9 on hand, 2 held");
    assertThat(room.reservationsOfOrder(order)).isEqualTo(2);
    room.assertAddsUp(sku);
  }

  @Test
  void aReservationThatTakesAVersionToTheLimitMakesItRunLow() {
    int limit = database.queryForObject("SELECT units FROM inventory.low_stock_limit", Integer.class);
    SkuId sku = room.with(limit + 2);

    Reservation first = room.reserve(line(sku, 1));
    assertThat(lowEvents(sku)).isZero();
    Reservation second = room.reserve(line(sku, 1));
    assertThat(lowEvents(sku)).isEqualTo(1);
    inventory.release(second.id());
    inventory.release(first.id());

    assertThat(lowEvents(sku)).as("a release frees units and never makes a version run low").isEqualTo(1);
    room.reserve(line(sku, 2));
    assertThat(lowEvents(sku)).isEqualTo(2);
  }

  // Moving

  @Test
  void aCommitKeepsTheUnitsHeld() {
    SkuId sku = room.with(5);
    Reservation held = room.reserve(line(sku, 2));

    assertThat(inventory.commit(held.id())).isEqualTo(done(ReservationStatus.COMMITTED));
    assertThat(inventory.commit(held.id())).isEqualTo(done(ReservationStatus.COMMITTED));

    assertThat(room.statusOf(held.id().value())).isEqualTo("COMMITTED");
    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 2 held");
    assertThat(room.history(sku)).hasSize(2);
  }

  @Test
  void aReleaseGivesTheUnitsBackOnce() {
    SkuId sku = room.with(5);
    Reservation active = room.reserve(line(sku, 2));

    assertThat(inventory.release(active.id())).isEqualTo(done(ReservationStatus.RELEASED));
    assertThat(inventory.release(active.id())).isEqualTo(done(ReservationStatus.RELEASED));
    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 0 held");

    Reservation committed = room.reserve(line(sku, 3));
    inventory.commit(committed.id());
    assertThat(inventory.release(committed.id())).isEqualTo(done(ReservationStatus.RELEASED));
    assertThat(inventory.release(committed.id())).isEqualTo(done(ReservationStatus.RELEASED));

    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 0 held");
    assertThat(room.history(sku))
        .containsExactly(
            "RECEIPT 5 0 then 5 0",
            "RESERVE 0 2 then 5 2",
            "RELEASE 0 -2 then 5 0",
            "RESERVE 0 3 then 5 3",
            "RELEASE 0 -3 then 5 0");
    assertThat(room.statusOf(active.id().value())).isEqualTo("RELEASED");
    room.assertAddsUp(sku);
  }

  @Test
  void aConsumeTakesTheUnitsOutOfTheShopOnce() {
    SkuId a = room.with(5);
    SkuId b = room.with(3);
    Reservation held = room.reserve(line(a, 2), line(b, 3));
    inventory.commit(held.id());

    assertThat(inventory.consume(held.id())).isEqualTo(done(ReservationStatus.CONSUMED));
    assertThat(inventory.consume(held.id())).isEqualTo(done(ReservationStatus.CONSUMED));

    assertThat(room.numbers(a)).isEqualTo("3 on hand, 0 held");
    assertThat(room.numbers(b)).isEqualTo("0 on hand, 0 held");
    assertThat(room.history(a)).last().isEqualTo("SALE -2 -2 then 3 0");
    assertThat(room.history(a)).hasSize(3);
    assertThat(room.history(b)).containsExactly(
        "RECEIPT 3 0 then 3 0", "RESERVE 0 3 then 3 3", "SALE -3 -3 then 0 0");
    room.assertAddsUp(a);
    room.assertAddsUp(b);
  }

  /** The table of the design, through the interface, and what each answer leaves in the database. */
  @ParameterizedTest(name = "{1} of a reservation that is {0}: {2}, then {3}")
  @CsvSource({
    "ACTIVE, COMMIT, DONE, COMMITTED",
    "ACTIVE, RELEASE, DONE, RELEASED",
    "ACTIVE, CONSUME, NOT_ALLOWED, ACTIVE",
    "COMMITTED, COMMIT, DONE, COMMITTED",
    "COMMITTED, RELEASE, DONE, RELEASED",
    "COMMITTED, CONSUME, DONE, CONSUMED",
    "RELEASED, COMMIT, NOT_ALLOWED, RELEASED",
    "RELEASED, RELEASE, DONE, RELEASED",
    "RELEASED, CONSUME, NOT_ALLOWED, RELEASED",
    "CONSUMED, COMMIT, DONE, CONSUMED",
    "CONSUMED, RELEASE, NOT_ALLOWED, CONSUMED",
    "CONSUMED, CONSUME, DONE, CONSUMED",
    // T8 and T11 of #152: only a consumed reservation comes back, once, and a reservation that came back moves no more.
    "ACTIVE, SEND_BACK, NOT_ALLOWED, ACTIVE",
    "COMMITTED, SEND_BACK, NOT_ALLOWED, COMMITTED",
    "RELEASED, SEND_BACK, NOT_ALLOWED, RELEASED",
    "CONSUMED, SEND_BACK, DONE, SENT_BACK",
    "SENT_BACK, COMMIT, DONE, SENT_BACK",
    "SENT_BACK, RELEASE, NOT_ALLOWED, SENT_BACK",
    "SENT_BACK, CONSUME, DONE, SENT_BACK",
    "SENT_BACK, SEND_BACK, DONE, SENT_BACK",
    // T7 and T10 of #401: the same for a return, and units come back one way only.
    "ACTIVE, TAKE_BACK, NOT_ALLOWED, ACTIVE",
    "COMMITTED, TAKE_BACK, NOT_ALLOWED, COMMITTED",
    "RELEASED, TAKE_BACK, NOT_ALLOWED, RELEASED",
    "CONSUMED, TAKE_BACK, DONE, RETURNED",
    "SENT_BACK, TAKE_BACK, NOT_ALLOWED, SENT_BACK",
    "RETURNED, COMMIT, DONE, RETURNED",
    "RETURNED, RELEASE, NOT_ALLOWED, RETURNED",
    "RETURNED, CONSUME, DONE, RETURNED",
    "RETURNED, SEND_BACK, NOT_ALLOWED, RETURNED",
    "RETURNED, TAKE_BACK, DONE, RETURNED"
  })
  void everyMoveFromEveryStatus(
      ReservationStatus from, String move, MoveOutcome outcome, ReservationStatus after) {
    SkuId sku = room.with(5);
    ReservationId id = room.reserve(line(sku, 2)).id();
    switch (from) {
      case ACTIVE -> {}
      case COMMITTED -> inventory.commit(id);
      case RELEASED -> inventory.release(id);
      case CONSUMED -> {
        inventory.commit(id);
        inventory.consume(id);
      }
      case SENT_BACK -> {
        inventory.commit(id);
        inventory.consume(id);
        inventory.sendBack(id, List.of(new UnitsBack(sku, 1)));
      }
      case RETURNED -> {
        inventory.commit(id);
        inventory.consume(id);
        inventory.takeBack(id, List.of(new UnitsBack(sku, 1)));
      }
    }
    List<String> before = room.history(sku);

    ReservationMove answer = moves(sku).get(move).apply(id);

    assertThat(answer).isEqualTo(new ReservationMove(outcome, after));
    assertThat(room.statusOf(id.value())).isEqualTo(after.name());
    assertThat(room.numbers(sku))
        .isEqualTo(
            switch (after) {
              case ACTIVE, COMMITTED -> "5 on hand, 2 held";
              case RELEASED -> "5 on hand, 0 held";
              case CONSUMED -> "3 on hand, 0 held";
              // One unit of two came back from a status before, and both when it came back here.
              case SENT_BACK -> from == ReservationStatus.SENT_BACK ? "4 on hand, 0 held" : "5 on hand, 0 held";
              case RETURNED -> from == ReservationStatus.RETURNED ? "4 on hand, 0 held" : "5 on hand, 0 held";
            });
    if (after == from) {
      assertThat(room.history(sku)).as("a move that changes nothing writes nothing").isEqualTo(before);
    }
    room.assertAddsUp(sku);
  }

  @ParameterizedTest
  @ValueSource(strings = {"COMMIT", "RELEASE", "CONSUME", "SEND_BACK", "TAKE_BACK"})
  void aMoveOfAReservationThatDoesNotExistIsRefused(String move) {
    var nobody = new ReservationId(UUID.randomUUID());

    assertRefused(() -> moves(room.with(1)).get(move).apply(nobody), "reservation_not_found");
  }

  @ParameterizedTest
  @ValueSource(strings = {"COMMIT", "RELEASE", "CONSUME", "SEND_BACK", "TAKE_BACK", "RESERVE"})
  void noCallRunsInsideAnOpenTransactionOfTheCaller(String call) {
    SkuId sku = room.with(5);
    Reservation held = room.reserve(line(sku, 2));
    var transaction = new TransactionTemplate(transactions);

    assertThatThrownBy(
            () ->
                transaction.executeWithoutResult(
                    status -> {
                      if (call.equals("RESERVE")) {
                        room.reserve(line(sku, 1));
                      } else {
                        moves(sku).get(call).apply(held.id());
                      }
                    }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("inside an open transaction");

    assertThat(room.statusOf(held.id().value())).isEqualTo("ACTIVE");
    assertThat(room.numbers(sku)).isEqualTo("5 on hand, 2 held");
  }

  // The database guards

  @Test
  void theShopMayChangeOnlyTheStatusOfAReservation() {
    assertThat(right("has_table_privilege('inventory.stock_reservations', 'INSERT')")).isTrue();
    assertThat(right("has_table_privilege('inventory.stock_reservation_lines', 'INSERT')")).isTrue();
    assertThat(right("has_column_privilege('inventory.stock_reservations', 'status', 'UPDATE')"))
        .isTrue();
    for (String column :
        List.of("id", "idempotency_key", "order_id", "hold_minutes", "created_at", "held_until")) {
      assertThat(
              right(
                  "has_column_privilege('inventory.stock_reservations', '%s', 'UPDATE')"
                      .formatted(column)))
          .as("may change %s", column)
          .isFalse();
    }
    for (String table : List.of("stock_reservations", "stock_reservation_lines")) {
      for (String what : List.of("DELETE", "TRUNCATE")) {
        assertThat(right("has_table_privilege('inventory.%s', '%s')".formatted(table, what)))
            .as("may %s %s", what, table)
            .isFalse();
      }
    }
    assertThat(right("has_table_privilege('inventory.stock_reservation_lines', 'UPDATE')")).isFalse();
    assertThat(right("has_function_privilege('inventory.stock_reservations_one_way()', 'EXECUTE')"))
        .isFalse();

    SkuId sku = room.with(5);
    ReservationId id = room.reserve(line(sku, 2)).id();
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE inventory.stock_reservations SET order_id = gen_random_uuid() WHERE id = ?",
                    id.value()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThatThrownBy(
            () ->
                database.update(
                    "DELETE FROM inventory.stock_reservation_lines WHERE reservation_id = ?", id.value()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  @Test
  void aStatusNeverGoesBackOrSkipsOne() {
    SkuId sku = room.with(10);
    ReservationId released = room.reserve(line(sku, 1)).id();
    inventory.release(released);
    ReservationId active = room.reserve(line(sku, 1)).id();
    ReservationId committed = room.reserve(line(sku, 1)).id();
    inventory.commit(committed);
    ReservationId consumed = room.reserve(line(sku, 1)).id();
    inventory.commit(consumed);
    inventory.consume(consumed);
    ReservationId sentBack = room.reserve(line(sku, 1)).id();
    inventory.commit(sentBack);
    inventory.consume(sentBack);
    inventory.sendBack(sentBack, List.of(new UnitsBack(sku, 1)));
    ReservationId returned = room.reserve(line(sku, 1)).id();
    inventory.commit(returned);
    inventory.consume(returned);
    inventory.takeBack(returned, List.of(new UnitsBack(sku, 0)));

    record Change(ReservationId id, String to) {}
    var refused =
        List.of(
            new Change(released, "ACTIVE"),
            new Change(released, "COMMITTED"),
            new Change(active, "ACTIVE"),
            new Change(active, "CONSUMED"),
            new Change(committed, "ACTIVE"),
            new Change(committed, "COMMITTED"),
            new Change(consumed, "COMMITTED"),
            new Change(consumed, "RELEASED"),
            new Change(active, "SENT_BACK"),
            new Change(committed, "SENT_BACK"),
            new Change(released, "SENT_BACK"),
            new Change(sentBack, "CONSUMED"),
            new Change(sentBack, "RELEASED"),
            new Change(sentBack, "SENT_BACK"),
            // T10 of #401.
            new Change(active, "RETURNED"),
            new Change(committed, "RETURNED"),
            new Change(released, "RETURNED"),
            new Change(sentBack, "RETURNED"),
            new Change(returned, "CONSUMED"),
            new Change(returned, "SENT_BACK"),
            new Change(returned, "RELEASED"),
            new Change(returned, "RETURNED"),
            new Change(active, "LOST"));
    for (Change change : refused) {
      assertThatThrownBy(
              () ->
                  database.update(
                      "UPDATE inventory.stock_reservations SET status = ? WHERE id = ?",
                      change.to(),
                      change.id().value()))
          .as("%s", change)
          .isInstanceOfSatisfying(
              DataIntegrityViolationException.class,
              refusal -> assertThat(ruleOf(refusal)).isEqualTo("stock_reservations_one_way"));
    }
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO inventory.stock_reservations
                           (idempotency_key, order_id, status, hold_minutes, created_at, held_until)
                    VALUES (gen_random_uuid(), gen_random_uuid(), 'COMMITTED', 30, now(), now() + interval '30 minutes')
                    """))
        .isInstanceOfSatisfying(
            DataIntegrityViolationException.class,
            refusal -> assertThat(ruleOf(refusal)).isEqualTo("stock_reservations_one_way"));

    assertThat(room.statusOf(released.value())).isEqualTo("RELEASED");
    assertThat(room.statusOf(active.value())).isEqualTo("ACTIVE");
    assertThat(room.statusOf(committed.value())).isEqualTo("COMMITTED");
    assertThat(room.statusOf(consumed.value())).isEqualTo("CONSUMED");
    assertThat(room.statusOf(sentBack.value())).isEqualTo("SENT_BACK");
    assertThat(room.statusOf(returned.value())).isEqualTo("RETURNED");
    room.assertAddsUp(sku);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          61 | now() + interval '61 minutes' | stock_reservations_hold_minutes
          0  | now() + interval '1 minute'   | stock_reservations_hold_minutes
          30 | now()                         | stock_reservations_held_after_made
          """)
  void aReservationThatBreaksARuleIsRefused(int hold, String until, String rule) {
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO inventory.stock_reservations
                           (idempotency_key, order_id, status, hold_minutes, created_at, held_until)
                    VALUES (gen_random_uuid(), gen_random_uuid(), 'ACTIVE', ?, now(), %s)
                    """
                        .formatted(until),
                    hold))
        .isInstanceOfSatisfying(
            DataIntegrityViolationException.class, refusal -> assertThat(ruleOf(refusal)).isEqualTo(rule));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, 10_001})
  void aLineThatBreaksARuleIsRefused(int units) {
    SkuId sku = room.with(5);
    ReservationId id = room.reserve(line(sku, 1)).id();

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO inventory.stock_reservation_lines VALUES (?, gen_random_uuid(), ?)",
                    id.value(),
                    units))
        .isInstanceOfSatisfying(
            DataIntegrityViolationException.class,
            refusal -> assertThat(ruleOf(refusal)).isEqualTo("stock_reservation_lines_quantity"));
  }

  @Test
  void theLockOrderIsThatOfPostgresql() {
    var ids =
        new ArrayList<>(
            List.of(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("7fffffff-ffff-ffff-ffff-ffffffffffff"),
                UUID.fromString("80000000-0000-0000-0000-000000000000"),
                UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"),
                UUID.fromString("00000000-0000-0000-7fff-ffffffffffff"),
                UUID.fromString("00000000-0000-0000-8000-000000000000"),
                UUID.fromString("00000000-0000-0000-ffff-ffffffffffff")));
    IntStream.range(0, 200).forEach(i -> ids.add(UUID.randomUUID()));

    List<UUID> byPostgresql =
        database.queryForList(
            "SELECT id FROM unnest(?::uuid[]) AS id ORDER BY id",
            UUID.class,
            (Object) ids.toArray(UUID[]::new));

    assertThat(ids.stream().sorted(LockOrder.OF_POSTGRESQL).toList()).isEqualTo(byPostgresql);
    // Otherwise the ids above would not tell the two orders apart.
    assertThat(ids.stream().sorted().toList()).isNotEqualTo(byPostgresql);
  }

  private List<UUID> sortedByPostgresql(List<SkuId> skus) {
    return database.queryForList(
        "SELECT id FROM unnest(?::uuid[]) AS id ORDER BY id",
        UUID.class,
        (Object) skus.stream().map(SkuId::value).toArray(UUID[]::new));
  }

  /** Each move by its name. A reservation of this one version comes back with every unit of a line of 2. */
  private Map<String, Function<ReservationId, ReservationMove>> moves(SkuId sku) {
    return Map.of(
        "TAKE_BACK",
        id -> inventory.takeBack(id, List.of(new UnitsBack(sku, 2))),
        "COMMIT",
        inventory::commit,
        "RELEASE",
        inventory::release,
        "CONSUME",
        inventory::consume,
        "SEND_BACK",
        id -> inventory.sendBack(id, List.of(new UnitsBack(sku, 2))));
  }

  private static ReservationMove done(ReservationStatus status) {
    return new ReservationMove(MoveOutcome.DONE, status);
  }

  private static void assertRefused(Runnable call, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ServiceException.class, refused -> assertThat(refused.errorCode().code()).isEqualTo(code));
  }

  private boolean right(String question) {
    return database.queryForObject("SELECT " + question, Boolean.class);
  }

  private long lowEvents(SkuId sku) {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'inventory.note_stock_low' AND serialized_event::jsonb #>> '{sku,value}' = ?
        """,
        Long.class,
        sku.value().toString());
  }
}
