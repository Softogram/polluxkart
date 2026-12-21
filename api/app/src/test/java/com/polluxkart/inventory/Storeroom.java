package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import org.postgresql.util.PSQLException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Stock for the tests of reservations, read and written with the rights of the running shop. Nothing can be
 * deleted from the history, so each test takes versions of its own.
 */
final class Storeroom {

  private final JdbcTemplate database;
  private final InventoryApi inventory;

  Storeroom(JdbcTemplate database, InventoryApi inventory) {
    this.database = database;
    this.inventory = inventory;
  }

  /** A version that nobody else uses, with this many units received. */
  SkuId with(int units) {
    var sku = new SkuId(UUID.randomUUID());
    receive(sku, units);
    return sku;
  }

  /**
   * A version whose id has its first bit set, or not. PostgreSQL puts one with the bit set after one
   * without, and Java's own {@code UUID.compareTo} puts it before, so two such versions tell the orders
   * apart every time.
   */
  SkuId withFirstBit(boolean set, int units) {
    UUID random = UUID.randomUUID();
    long first =
        set ? random.getMostSignificantBits() | Long.MIN_VALUE : random.getMostSignificantBits() & Long.MAX_VALUE;
    var sku = new SkuId(new UUID(first, random.getLeastSignificantBits()));
    receive(sku, units);
    return sku;
  }

  /** As an admin's receipt would. */
  void receive(SkuId sku, int units) {
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, actor_id, idempotency_key)
        VALUES (?, 'RECEIPT', ?, gen_random_uuid(), gen_random_uuid())
        """,
        sku.value(),
        units);
  }

  /** The name of the database rule that refused a statement, from the error that PostgreSQL sent. */
  static String ruleOf(Throwable refusal) {
    for (Throwable cause = refusal; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException database && database.getServerErrorMessage() != null) {
        return database.getServerErrorMessage().getConstraint();
      }
    }
    throw new AssertionError("no answer from PostgreSQL in " + refusal);
  }

  static ReserveStock.Line line(SkuId sku, int units) {
    return new ReserveStock.Line(sku, units);
  }

  /** A new order, with a key of its own, for 30 minutes. */
  static ReserveStock forANewOrder(ReserveStock.Line... lines) {
    return new ReserveStock(UUID.randomUUID(), new OrderId(UUID.randomUUID()), List.of(lines), 30);
  }

  Reservation reserve(ReserveStock.Line... lines) {
    return inventory.reserve(forANewOrder(lines));
  }

  /** Such as "10 on hand, 2 held", or "no row" for a version that never had a movement. */
  String numbers(SkuId sku) {
    List<String> rows =
        database.query(
            "SELECT on_hand, reserved FROM inventory.stock WHERE sku_id = ?",
            (row, number) -> row.getInt("on_hand") + " on hand, " + row.getInt("reserved") + " held",
            sku.value());
    return rows.isEmpty() ? "no row" : rows.getFirst();
  }

  /** Oldest first, such as "RESERVE 0 2 then 10 2". */
  List<String> history(SkuId sku) {
    return database.query(
        """
        SELECT reason, delta_on_hand, delta_reserved, on_hand_after, reserved_after
          FROM inventory.stock_movements WHERE sku_id = ? ORDER BY id
        """,
        (row, number) ->
            "%s %d %d then %d %d"
                .formatted(
                    row.getString("reason"),
                    row.getInt("delta_on_hand"),
                    row.getInt("delta_reserved"),
                    row.getInt("on_hand_after"),
                    row.getInt("reserved_after")),
        sku.value());
  }

  /** The order that each movement of an order names, oldest first. */
  List<UUID> ordersInHistory(SkuId sku) {
    return database.queryForList(
        "SELECT order_id FROM inventory.stock_movements WHERE sku_id = ? AND order_id IS NOT NULL ORDER BY id",
        UUID.class,
        sku.value());
  }

  long reservationsOf(SkuId sku) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_reservation_lines WHERE sku_id = ?", Long.class, sku.value());
  }

  long reservationsOfOrder(OrderId order) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_reservations WHERE order_id = ?", Long.class, order.value());
  }

  String statusOf(UUID reservation) {
    return database.queryForObject(
        "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, reservation);
  }

  /**
   * The numbers break no rule, they equal the sum of the history, each movement begins where the one before
   * it ended, and what is held equals the lines of the reservations that are active or committed.
   */
  void assertAddsUp(SkuId sku) {
    Map<String, Object> sums =
        database.queryForMap(
            """
            SELECT stock.on_hand, stock.reserved,
                   sum(delta_on_hand) AS sum_on_hand, sum(delta_reserved) AS sum_reserved
              FROM inventory.stock JOIN inventory.stock_movements USING (sku_id)
             WHERE sku_id = ?
             GROUP BY stock.on_hand, stock.reserved
            """,
            sku.value());
    int onHand = (int) sums.get("on_hand");
    int reserved = (int) sums.get("reserved");
    assertThat(((Number) sums.get("sum_on_hand")).intValue()).isEqualTo(onHand);
    assertThat(((Number) sums.get("sum_reserved")).intValue()).isEqualTo(reserved);
    int stepOnHand = 0;
    int stepReserved = 0;
    for (String line : history(sku)) {
      String[] parts = line.split(" ");
      stepOnHand += Integer.parseInt(parts[1]);
      stepReserved += Integer.parseInt(parts[2]);
      assertThat(line).endsWith("then " + stepOnHand + " " + stepReserved);
      assertThat(stepReserved)
          .as("held units in the history of %s: %s", sku, line)
          .isBetween(0, stepOnHand);
    }
    long inLiveReservations =
        database.queryForObject(
            """
            SELECT coalesce(sum(quantity), 0) FROM inventory.stock_reservation_lines
              JOIN inventory.stock_reservations ON id = reservation_id
             WHERE sku_id = ? AND status IN ('ACTIVE', 'COMMITTED')
            """,
            Long.class,
            sku.value());
    assertThat(inLiveReservations)
        .as("units that live reservations of %s hold, against its number of held units", sku)
        .isEqualTo(reserved);
  }

  /**
   * Starts every piece of work at the same moment, behind one gate, and gives back what each returned, in
   * order. Without the gate the threads would run one after another and prove nothing.
   */
  static <T> List<T> atOnce(int count, IntFunction<Callable<T>> work) throws Exception {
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
