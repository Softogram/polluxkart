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
 * The units of a delivered order whose return the shop accepted (#401), through the interface that the order service
 * calls, over a real database with the rights of the running shop. The units that passed the shop's check go back on
 * sale, with one movement RETURN for each version, once; the others are written off, with no movement. Each test takes
 * versions and orders of its own. The ids are those of docs/design/test/issue-401-accept-returns.md; T7 and T10 are in
 * {@link ReservationsTest}, with every other move of a reservation.
 */
@IntegrationTest
class StockReturnedTest {

  @Autowired private InventoryApi inventory;
  @Autowired private JdbcTemplate database;

  private Storeroom room;

  @BeforeEach
  void open() {
    room = new Storeroom(database, inventory);
  }

  /**
   * T6: a consumed reservation of two versions comes back with one unit of the first and none of the second: one
   * movement RETURN for the first, none for the second, and the same again changes nothing.
   */
  @Test
  void theUnitsThatPassedTheCheckGoBackOnSaleOnce() {
    SkuId phone = room.with(5);
    SkuId cover = room.with(5);
    ReservationId id = consumed(line(phone, 2), line(cover, 1));
    assertThat(room.numbers(phone)).isEqualTo("3 on hand, 0 held");
    List<UnitsBack> back = List.of(new UnitsBack(cover, 0), new UnitsBack(phone, 1));

    ReservationMove first = inventory.takeBack(id, back);
    ReservationMove again = inventory.takeBack(id, back);

    assertThat(first).isEqualTo(new ReservationMove(MoveOutcome.DONE, ReservationStatus.RETURNED));
    assertThat(again).isEqualTo(first);
    assertThat(room.statusOf(id.value())).isEqualTo("RETURNED");
    assertThat(room.numbers(phone)).isEqualTo("4 on hand, 0 held");
    assertThat(room.numbers(cover)).as("its unit is written off").isEqualTo("4 on hand, 0 held");
    assertThat(room.history(phone)).last().isEqualTo("RETURN 1 0 then 4 0");
    assertThat(room.history(cover)).last().isEqualTo("SALE -1 -1 then 4 0");
    assertThat(room.ordersInHistory(phone)).last().isEqualTo(orderOf(id));
    assertThat(inventory.sendBack(id, back))
        .as("a returned order never also comes back undelivered")
        .isEqualTo(new ReservationMove(MoveOutcome.NOT_ALLOWED, ReservationStatus.RETURNED));
    assertThat(room.numbers(phone)).isEqualTo("4 on hand, 0 held");
    room.assertAddsUp(phone);
    room.assertAddsUp(cover);
  }

  /**
   * T8: units back that leave out a version, name another, name one twice or name more units than it held are a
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
      assertThatThrownBy(() -> inventory.takeBack(id, wrong))
          .as("%s", wrong)
          .isInstanceOf(IllegalArgumentException.class);
    }

    assertThat(room.statusOf(id.value())).isEqualTo("CONSUMED");
    assertThat(room.history(phone)).isEqualTo(before);
    assertThat(room.numbers(phone)).isEqualTo("3 on hand, 0 held");
  }

  /**
   * T9: a movement RETURN written by hand, as the running shop may, for an order whose return was not accepted, for one
   * whose parcel came back undelivered, for a version that it did not hold, or for more units than it held, and a
   * movement RTO for a returned order: the database refuses each.
   */
  @Test
  void theDatabaseTakesUnitsBackOnlyAsTheyCameBack() {
    SkuId phone = room.with(6);
    SkuId other = room.with(5);
    ReservationId delivered = consumed(line(phone, 2));
    ReservationId sentBack = consumed(line(phone, 2));
    inventory.sendBack(sentBack, List.of(new UnitsBack(phone, 0)));
    ReservationId returned = consumed(line(phone, 2));
    inventory.takeBack(returned, List.of(new UnitsBack(phone, 1)));
    List<String> before = room.history(phone);

    assertThat(refusalOf("RETURN", phone, 1, orderOf(delivered))).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf("RETURN", phone, 1, orderOf(sentBack))).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf("RETURN", phone, 1, UUID.randomUUID())).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf("RETURN", other, 1, orderOf(returned))).isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf("RETURN", phone, 2, orderOf(returned)))
        .as("one is back already")
        .isEqualTo("stock_movements_back_as_sent");
    assertThat(refusalOf("RTO", phone, 1, orderOf(returned))).isEqualTo("stock_movements_back_as_sent");

    assertThat(room.history(phone)).isEqualTo(before);
    assertThat(backBy("RETURN", phone, 1, orderOf(returned))).as("the unit that was written off, after all").isOne();
    assertThat(refusalOf("RETURN", phone, 1, orderOf(returned))).isEqualTo("stock_movements_back_as_sent");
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

  private int backBy(String reason, SkuId sku, int units, UUID order) {
    return database.update(
        "INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, order_id) VALUES (?, ?, ?, ?)",
        sku.value(),
        reason,
        units,
        order);
  }

  private String refusalOf(String reason, SkuId sku, int units, UUID order) {
    try {
      backBy(reason, sku, units, order);
    } catch (DataIntegrityViolationException refused) {
      return ruleOf(refused);
    }
    throw new AssertionError("the database took " + units + " units of " + sku.value() + " back as " + reason);
  }
}
