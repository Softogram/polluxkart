package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for shipping and delivering a replacement (#435), whatever the program does: each
 * statement is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule
 * only. The orders are walked, with one line of one phone. The ids are those of
 * docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
class ReplacementShipTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000435"));

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /** T1: a replacement ship request belongs to an order at REPLACEMENT_DUE, and to no order before or after it. */
  @Test
  void aRequestBelongsToAnOrderWhoseReplacementIsDue() {
    for (OrderStatus status : List.of(OrderStatus.DELIVERED, OrderStatus.RETURN_REQUESTED, OrderStatus.RETURNED)) {
      Placed order = walk().at(status, false, shopper(), ADMIN);
      assertThatThrownBy(() -> request(order, UUID.randomUUID(), UUID.randomUUID(), "AGAIN-T1"))
          .as(status.name())
          .hasMessageContaining("replacement_ship_requests_of_due_orders");
    }
    Placed replaced = walk().at(OrderStatus.REPLACED, false, shopper(), ADMIN);
    assertThatThrownBy(() -> request(replaced, UUID.randomUUID(), UUID.randomUUID(), "AGAIN-T1"))
        .as("a replacement that was delivered")
        .hasMessageContaining("replacement_ship_requests_of_due_orders");

    Placed due = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    request(due, UUID.randomUUID(), replacementStockOf(due), "AGAIN-T1");
    assertThat(requestsOf(due)).isOne();
  }

  /** T2: the request never sells the units whose parcel left with the sale. */
  @Test
  void aRequestSellsUnitsOfItsOwn() {
    Placed due = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    UUID sold = database.queryForObject("SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, due.id().value());

    assertThatThrownBy(() -> request(due, UUID.randomUUID(), sold, "AGAIN-T2"))
        .hasMessageContaining("replacement_ship_requests_new_stock");

    assertThat(requestsOf(due)).isZero();
  }

  /** T3: one request for each order, each key once, and a tracking number of 1 to 40 signs. */
  @Test
  void oneRequestForEachOrderAndEachKeyOnce() {
    Placed due = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    UUID key = UUID.randomUUID();
    assertThatThrownBy(() -> request(due, UUID.randomUUID(), replacementStockOf(due), "A".repeat(41)))
        .hasMessageContaining("replacement_ship_requests_tracking_number_length");
    assertThatThrownBy(() -> request(due, UUID.randomUUID(), replacementStockOf(due), ""))
        .hasMessageContaining("replacement_ship_requests_tracking_number_length");
    request(due, key, replacementStockOf(due), "A".repeat(40));

    assertThatThrownBy(() -> request(due, UUID.randomUUID(), replacementStockOf(due), "AGAIN-T3"))
        .as("a second request of the order")
        .hasMessageContaining("replacement_ship_requests_order_once");
    assertThatThrownBy(() -> request(other, key, replacementStockOf(other), "AGAIN-T3"))
        .as("the key of another order's request")
        .hasMessageContaining("replacement_ship_requests_key_once");

    assertThat(requestsOf(due)).isOne();
    assertThat(requestsOf(other)).isZero();
  }

  /** T4: the replacement leaves only as its request asked, with the request's key, and then only to be delivered. */
  @Test
  void theMoveFollowsTheRequest() {
    Placed due = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    assertThatThrownBy(() -> move(due, "REPLACEMENT_DUE", "REPLACEMENT_SHIPPED", UUID.randomUUID()))
        .as("without a request")
        .hasMessageContaining("order_status_history_replacement_shipped_as_asked");
    UUID key = UUID.randomUUID();
    request(due, key, replacementStockOf(due), "AGAIN-T4");
    assertThatThrownBy(() -> move(due, "REPLACEMENT_DUE", "REPLACEMENT_SHIPPED", UUID.randomUUID()))
        .as("with another key")
        .hasMessageContaining("order_status_history_replacement_shipped_as_asked");
    assertThatThrownBy(() -> move(due, "REPLACEMENT_DUE", "REPLACED", UUID.randomUUID()))
        .as("delivered before it left")
        .hasMessageContaining("order_status_history_move_allowed");
    assertThat(statusOf(due)).isEqualTo("REPLACEMENT_DUE");

    move(due, "REPLACEMENT_DUE", "REPLACEMENT_SHIPPED", key);

    assertThat(statusOf(due)).isEqualTo("REPLACEMENT_SHIPPED");
    for (String to : List.of("SHIPPED", "DELIVERED", "RETURN_REQUESTED", "REPLACEMENT_DUE", "CANCELLED")) {
      assertThatThrownBy(() -> move(due, "REPLACEMENT_SHIPPED", to, UUID.randomUUID()))
          .as(to)
          .hasMessageContaining("order_status_history_move_allowed");
    }
    move(due, "REPLACEMENT_SHIPPED", "REPLACED", UUID.randomUUID());
    assertThat(statusOf(due)).isEqualTo("REPLACED");
  }

  /** T5: a request stays as it was written: the running shop neither changes nor deletes its row. */
  @Test
  void aRequestStaysAsItWasWritten() {
    Placed shipped = walk().at(OrderStatus.REPLACEMENT_SHIPPED, false, shopper(), ADMIN);
    assertThat(requestsOf(shipped)).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.replacement_ship_requests SET tracking_number = 'OTHER' WHERE order_id = ?",
            "UPDATE orders.replacement_ship_requests SET reservation_id = gen_random_uuid() WHERE order_id = ?",
            "DELETE FROM orders.replacement_ship_requests WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, shipped.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(requestsOf(shipped)).isOne();
  }

  /**
   * T6: the replacement row is written only while its order is at REPLACEMENT_DUE (replacements_as_moved, #403), and
   * nothing lets the order leave REPLACEMENT_DUE first in the same transaction: the move needs a request, and a
   * request needs the replacement. Each try is one transaction, and leaves the order as it was.
   */
  @Test
  void anOrderCannotMoveOnBeforeItsReplacementIsWritten() {
    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);

    assertThatThrownBy(
            () ->
                inOneTransaction(
                    () -> {
                      UUID moved = dueWithoutItsReplacement(order);
                      move(order, "REPLACEMENT_DUE", "REPLACEMENT_SHIPPED", UUID.randomUUID());
                      replacement(order, moved);
                    }))
        .as("the next move, and then the replacement")
        .hasMessageContaining("order_status_history_replacement_shipped_as_asked");
    assertThatThrownBy(
            () ->
                inOneTransaction(
                    () -> {
                      UUID moved = dueWithoutItsReplacement(order);
                      request(order, UUID.randomUUID(), UUID.randomUUID(), "AGAIN-T6");
                      replacement(order, moved);
                    }))
        .as("a request before the replacement")
        .hasMessageContaining("replacement_ship_requests_order_id_fkey");
    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");

    Placed shipped = walk().at(OrderStatus.REPLACEMENT_SHIPPED, false, shopper(), ADMIN);
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.replacements (order_id, move_id, reservation_id)"
                        + " SELECT order_id, id, gen_random_uuid() FROM orders.order_status_history"
                        + " WHERE order_id = ? AND to_status = 'REPLACEMENT_SHIPPED'",
                    shipped.id().value()))
        .as("a replacement of an order whose replacement left")
        .hasMessageContaining("replacements_as_moved");
  }

  /**
   * T7: an order in cash keeps its cash collected while its replacement is on its way and once it was delivered, and
   * owes nothing back.
   */
  @Test
  void aReplacedOrderInCashKeepsItsCashCollected() {
    for (OrderStatus status : List.of(OrderStatus.REPLACEMENT_SHIPPED, OrderStatus.REPLACED)) {
      Placed order = walk().at(status, true, shopper(), ADMIN);
      assertThat(paymentOf(order)).isEqualTo("COD_COLLECTED");
      assertThatThrownBy(
              () ->
                  inOneTransaction(
                      () ->
                          database.update(
                              "UPDATE orders.orders SET payment_status = 'REFUND_PENDING' WHERE id = ?",
                              order.id().value())))
          .as(status.name())
          .hasStackTraceContaining("orders_cash_collected_when_replacing");
      assertThat(paymentOf(order)).isEqualTo("COD_COLLECTED");
    }
  }

  /**
   * M1 and M2: the table of moves names both moves by an admin with no note required; an order whose replacement is on
   * its way is under way, so its shopper keeps the account until it arrives (#167), and a replaced order is not.
   */
  @Test
  void theMovesAreAnAdminsAndTheShippedReplacementIsUnderWay() {
    assertThat(
            database.queryForList(
                "SELECT from_status || ' ' || to_status || ' ' || actor || ' ' || note_required FROM orders.status_moves"
                    + " WHERE from_status IN ('REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED')"
                    + " OR to_status IN ('REPLACEMENT_SHIPPED', 'REPLACED') ORDER BY 1",
                String.class))
        .containsExactly("REPLACEMENT_DUE REPLACEMENT_SHIPPED ADMIN false", "REPLACEMENT_SHIPPED REPLACED ADMIN false");
    assertThat(database.queryForObject("SELECT orders.is_under_way('REPLACEMENT_SHIPPED')", Boolean.class)).isTrue();
    assertThat(database.queryForObject("SELECT orders.is_under_way('REPLACED')", Boolean.class)).isFalse();
  }

  // Helpers.

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private void inOneTransaction(Runnable statements) {
    new TransactionTemplate(transactions).executeWithoutResult(status -> statements.run());
  }

  /** The move to REPLACEMENT_DUE and what came back of each line, without the replacement, and the move's id. */
  private UUID dueWithoutItsReplacement(Placed order) {
    UUID moved =
        database.queryForObject(
            """
            INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, move_key, at)
            VALUES (?, 'RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', ?, ?, ?)
            RETURNING id
            """,
            UUID.class,
            order.id().value(),
            ADMIN.value(),
            UUID.randomUUID(),
            Timestamp.from(Instant.now()));
    database.update(
        """
        INSERT INTO orders.returned_lines (order_id, position, units_back)
        SELECT order_id, position, quantity FROM orders.order_items WHERE order_id = ?
        """,
        order.id().value());
    return moved;
  }

  private void replacement(Placed order, UUID move) {
    database.update(
        "INSERT INTO orders.replacements (order_id, move_id, reservation_id) VALUES (?, ?, gen_random_uuid())",
        order.id().value(),
        move);
  }

  private void request(Placed order, UUID key, UUID reservation, String trackingNumber) {
    database.update(
        """
        INSERT INTO orders.replacement_ship_requests
            (order_id, request_key, courier_id, tracking_number, reservation_id, asked_by, asked_at)
        VALUES (?, ?, ?, ?, ?, ?, now())
        """,
        order.id().value(),
        key,
        ShipRequestRows.NO_COURIER,
        trackingNumber,
        reservation,
        ADMIN.value());
  }

  /** A move written by hand. A delivery of the replacement carries its day, today in India (#455). */
  private void move(Placed order, String from, String to, UUID key) {
    Instant now = Instant.now();
    database.update(
        """
        INSERT INTO orders.order_status_history
            (order_id, from_status, to_status, actor, actor_id, move_key, at, delivered_on)
        VALUES (?, ?, ?, 'ADMIN', ?, ?, ?, ?)
        """,
        order.id().value(),
        from,
        to,
        ADMIN.value(),
        key,
        Timestamp.from(now),
        Transitions.delivers(OrderStatus.valueOf(from), OrderStatus.valueOf(to)) ? DeliveryDays.dayOf(now) : null);
  }

  private UUID replacementStockOf(Placed order) {
    return database.queryForObject(
        "SELECT reservation_id FROM orders.replacements WHERE order_id = ?", UUID.class, order.id().value());
  }

  private int requestsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.replacement_ship_requests WHERE order_id = ?", Integer.class, order.id().value());
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
