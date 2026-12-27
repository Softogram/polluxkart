package com.polluxkart.inventory;

import static com.polluxkart.inventory.Storeroom.line;
import static com.polluxkart.inventory.Storeroom.ruleOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The units of an order whose parcel came back undelivered (#152), through the interface that the order service calls,
 * over a real database with the rights of the running shop. The units that passed the shop's check go back on sale,
 * with one movement RTO for each version, once; the others are written off, with no movement. Each test takes versions
 * and orders of its own. The ids are those of docs/design/test/issue-152-returned-to-origin.md; T8 and T11 are in
 * {@link ReservationsTest}, with every other move of a reservation.
 */
@IntegrationTest
class StockSentBackTest {

  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;

  private Storeroom room;

  @BeforeEach
  void open() {
    room = new Storeroom(database, inventory);
  }

  /**
   * T7: a consumed reservation of two versions comes back with one unit of the first and none of the second: one
   * movement RTO for the first, none for the second, and the same again changes nothing.
   */
  @Test
  void theUnitsThatPassedTheCheckGoBackOnSaleOnce() {
    SkuId phone = room.with(5);
    SkuId cover = room.with(5);
    ReservationId id = consumed(line(phone, 2), line(cover, 1));
    assertThat(room.numbers(phone)).isEqualTo("3 on hand, 0 held");
    List<UnitsBack> back = List.of(new UnitsBack(cover, 0), new UnitsBack(phone, 1));

    ReservationMove first = inventory.sendBack(id, back);
    ReservationMove again = inventory.sendBack(id, back);

    assertThat(first).isEqualTo(new ReservationMove(MoveOutcome.DONE, ReservationStatus.SENT_BACK));
    assertThat(again).isEqualTo(first);
    assertThat(room.statusOf(id.value())).isEqualTo("SENT_BACK");
    assertThat(room.numbers(phone)).isEqualTo("4 on hand, 0 held");
    assertThat(room.numbers(cover)).as("its unit is written off").isEqualTo("4 on hand, 0 held");
    assertThat(room.history(phone)).last().isEqualTo("RTO 1 0 then 4 0");
    assertThat(room.history(cover)).last().isEqualTo("SALE -1 -1 then 4 0");
    assertThat(room.ordersInHistory(phone)).last().isEqualTo(orderOf(id));
    room.assertAddsUp(phone);
    room.assertAddsUp(cover);
  }

  /**
   * T9: units back that leave out a version, name another, name one twice or name more units than it held are a
   * mistake of the caller, and change nothing.
   */
  @Test
  void unitsBackThatDoNotFitTheReservationChangeNothing() {
    SkuId phone = room.with(5);
    SkuId cover = room.with(5);
    SkuId other = room.with(5);
    ReservationId id = consumed(line(phone, 2), line(cover, 1));
    List<String> before = room.history(phone);

    for (List<UnitsBack> wrong :
        List.of(
            List.of(new UnitsBack(phone, 2)),
            List.of(new UnitsBack(phone, 2), new UnitsBack(other, 0)),
            List.of(new UnitsBack(phone, 2), new UnitsBack(cover, 1), new UnitsBack(other, 0)),
            List.of(new UnitsBack(phone, 1), new UnitsBack(phone, 1)),
            List.of(new UnitsBack(phone, 3), new UnitsBack(cover, 1)),
            List.of(new UnitsBack(phone, 2), new UnitsBack(cover, 2)))) {
      assertThatThrownBy(() -> inventory.sendBack(id, wrong))
          .as("%s", wrong)
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> new UnitsBack(phone, -1)).isInstanceOf(IllegalArgumentException.class);

    assertThat(room.statusOf(id.value())).isEqualTo("CONSUMED");
    assertThat(room.history(phone)).isEqualTo(before);
    assertThat(room.numbers(phone)).isEqualTo("3 on hand, 0 held");
  }

  /**
   * T10: a movement RTO written by hand, as the running shop may, for an order whose reservation did not come back,
   * for a version that it did not hold, or for more units than it held: the database refuses each.
   */
  @Test
  void theDatabaseTakesUnitsBackOnlyAsTheyCameBack() {
    SkuId phone = room.with(5);
    SkuId other = room.with(5);
    ReservationId shipped = consumed(line(phone, 2));
    ReservationId cameBack = consumed(line(phone, 2));
    inventory.sendBack(cameBack, List.of(new UnitsBack(phone, 1)));
    List<String> before = room.history(phone);

    assertThat(refusalOf(phone, 1, orderOf(shipped))).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf(phone, 1, UUID.randomUUID())).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf(other, 1, orderOf(cameBack))).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf(phone, 2, orderOf(cameBack))).as("one is back already").isEqualTo("stock_movements_back_as_sent");

    assertThat(room.history(phone)).isEqualTo(before);
    assertThat(backBy(phone, 1, orderOf(cameBack))).as("the unit that was written off, after all").isOne();
    assertThat(refusalOf(phone, 1, orderOf(cameBack))).isEqualTo("stock_movements_back_as_sent");
    room.assertAddsUp(phone);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** A reservation of an order that was confirmed and shipped. */
  private ReservationId consumed(ReserveStock.Line... lines) {
    ReservationId id = room.reserve(lines).id();
    inventory.commit(id);
    inventory.consume(id);
    return id;
  }

  private UUID orderOf(ReservationId reservation) {
    return database.queryForObject(
        "SELECT order_id FROM inventory.stock_reservations WHERE id = ?", UUID.class, reservation.value());
  }

  private int backBy(SkuId sku, int units, UUID order) {
    return database.update(
        "INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, order_id) VALUES (?, 'RTO', ?, ?)",
        sku.value(),
        units,
        order);
  }

  private String refusalOf(SkuId sku, int units, UUID order) {
    try {
      backBy(sku, units, order);
    } catch (DataIntegrityViolationException refused) {
      return ruleOf(refused);
    }
    throw new AssertionError("the database took " + units + " units of " + sku.value() + " back");
  }
}
