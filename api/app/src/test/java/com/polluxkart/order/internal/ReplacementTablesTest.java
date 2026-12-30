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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for a return accepted with a replacement (#403), whatever the program does: each
 * statement is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule
 * only. The orders are walked, with one line of one phone. The ids are those of
 * docs/design/test/issue-403-replacement.md.
 */
@IntegrationTest
class ReplacementTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000403"));

  private static final String NOTE = "Its screen is cracked.";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /**
   * T1: a replacement belongs to an order at REPLACEMENT_DUE and to that order's move there, and holds its units with a
   * reservation of its own, never the one whose parcel left.
   */
  @Test
  void aReplacementBelongsToItsOrdersMoveAndHoldsStockOfItsOwn() {
    Placed asked = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);
    UUID askedMove = lastMoveOf(asked);
    assertThatThrownBy(() -> replacement(asked, askedMove, UUID.randomUUID()))
        .as("an order that waits for its return")
        .hasMessageContaining("replacements_as_moved");

    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    assertThatThrownBy(() -> replace(order, null, move -> {
              lines(order, 1);
              replacement(order, lastMoveOf(other), UUID.randomUUID());
            }))
        .as("the move of another order")
        .hasMessageContaining("replacements_as_moved");
    assertThatThrownBy(() -> replace(order, null, move -> {
              lines(order, 1);
              replacement(order, move, reservationOf(order));
            }))
        .as("the stock of the parcel that left")
        .hasMessageContaining("replacements_hold_new_stock");
    assertThatThrownBy(() -> replace(order, null, move -> {
              lines(order, 1);
              replacement(order, move, reservationOfReplacement(other));
            }))
        .as("the stock of another order's replacement")
        .hasMessageContaining("replacements_reservation_id_key");
    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");

    replace(order, null, move -> {
      lines(order, 1);
      replacement(order, move, UUID.randomUUID());
    });

    assertThat(statusOf(order)).isEqualTo("REPLACEMENT_DUE");
    assertThat(replacementsOf(order)).isOne();
    assertThatThrownBy(() -> replacement(order, lastMoveOf(order), UUID.randomUUID()))
        .as("one replacement for each order")
        .hasMessageContaining("replacements_pkey");
  }

  /**
   * T2: when the transaction of a move to REPLACEMENT_DUE ends, the order has its replacement, every line has its row
   * of what came back, and a unit written off has a note that says why.
   */
  @Test
  void aMoveToReplacementDueNeedsItsReplacementAndWhatCameBack() {
    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);

    assertThatThrownBy(() -> replace(order, NOTE, move -> lines(order, 1)))
        .hasStackTraceContaining("order_status_history_replacement_held");
    assertThatThrownBy(() -> replace(order, NOTE, move -> replacement(order, move, UUID.randomUUID())))
        .hasStackTraceContaining("order_status_history_return_checked");
    assertThatThrownBy(() -> replace(order, null, move -> {
              lines(order, 0);
              replacement(order, move, UUID.randomUUID());
            }))
        .as("written off without a note")
        .hasStackTraceContaining("order_status_history_return_checked");
    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");
    assertThat(replacementsOf(order)).isZero();

    replace(order, NOTE, move -> {
      lines(order, 0);
      replacement(order, move, UUID.randomUUID());
    });

    assertThat(statusOf(order)).isEqualTo("REPLACEMENT_DUE");
  }

  /** T3: a replacement stays as it was accepted: the running shop neither changes nor deletes its row. */
  @Test
  void aReplacementStaysAsItWasAccepted() {
    Placed order = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    assertThat(replacementsOf(order)).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.replacements SET reservation_id = gen_random_uuid() WHERE order_id = ?",
            "DELETE FROM orders.replacements WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(replacementsOf(order)).isOne();
  }

  /**
   * T4: an order in cash waits for its replacement only with its cash collected, and owes nothing back while it does.
   */
  @Test
  void aReplacedOrderInCashKeepsItsCashCollected() {
    Placed pending = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    assertThatThrownBy(() -> replace(pending, null, move -> {
              lines(pending, 1);
              replacement(pending, move, UUID.randomUUID());
            }))
        .as("its cash never recorded")
        .hasStackTraceContaining("orders_cash_collected_when_replacing");
    assertThat(statusOf(pending)).isEqualTo("RETURN_REQUESTED");

    Placed replaced = walk().at(OrderStatus.REPLACEMENT_DUE, true, shopper(), ADMIN);
    assertThat(paymentOf(replaced)).isEqualTo("COD_COLLECTED");
    assertThatThrownBy(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        status ->
                            database.update(
                                "UPDATE orders.orders SET payment_status = 'REFUND_PENDING' WHERE id = ?",
                                replaced.id().value())))
        .as("owed, and not returned")
        .hasStackTraceContaining("orders_cash_collected_when_replacing");
    assertThat(paymentOf(replaced)).isEqualTo("COD_COLLECTED");
  }

  /**
   * T5: the table of moves names the move by an admin with no note required, and an order whose replacement is due is
   * under way, so its shopper keeps the account until it arrives (#167).
   */
  @Test
  void theMoveIsAnAdminsAndTheOrderIsUnderWay() {
    assertThat(
            database.queryForList(
                "SELECT from_status || ' ' || actor || ' ' || note_required FROM orders.status_moves"
                    + " WHERE to_status = 'REPLACEMENT_DUE'",
                String.class))
        .containsExactly("RETURN_REQUESTED ADMIN false");
    assertThat(
            database.queryForList(
                "SELECT to_status FROM orders.status_moves WHERE from_status = 'REPLACEMENT_DUE'", String.class))
        .as("it leads only to its shipping (#435)")
        .containsExactly("REPLACEMENT_SHIPPED");
    assertThat(database.queryForObject("SELECT orders.is_under_way('REPLACEMENT_DUE')", Boolean.class)).isTrue();
    assertThat(database.queryForObject("SELECT orders.is_under_way('RETURNED')", Boolean.class)).isFalse();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** What a statement does with the move's id, in the move's transaction. */
  private interface Rows {
    void write(UUID move);
  }

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  /**
   * A return accepted with a replacement by an admin, as a row of its history, and then these statements, in one
   * transaction. The cash of an order in cash is not recorded here.
   */
  private void replace(Placed order, @Nullable String note, Rows rows) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              UUID move =
                  database.queryForObject(
                      """
                      INSERT INTO orders.order_status_history
                          (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
                      VALUES (?, 'RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', ?, ?, ?, ?)
                      RETURNING id
                      """,
                      UUID.class,
                      order.id().value(),
                      ADMIN.value(),
                      note,
                      UUID.randomUUID(),
                      Timestamp.from(Instant.now()));
              rows.write(move);
            });
  }

  /** Every line of the order with this many units back. */
  private void lines(Placed order, int unitsBack) {
    database.update(
        """
        INSERT INTO orders.returned_lines (order_id, position, units_back)
        SELECT order_id, position, ? FROM orders.order_items WHERE order_id = ?
        """,
        unitsBack,
        order.id().value());
  }

  private void replacement(Placed order, UUID move, UUID reservation) {
    database.update(
        "INSERT INTO orders.replacements (order_id, move_id, reservation_id) VALUES (?, ?, ?)",
        order.id().value(),
        move,
        reservation);
  }

  private UUID lastMoveOf(Placed order) {
    return database.queryForObject(
        "SELECT id FROM orders.order_status_history WHERE order_id = ? ORDER BY at DESC, id DESC LIMIT 1",
        UUID.class,
        order.id().value());
  }

  private UUID reservationOf(Placed order) {
    return database.queryForObject(
        "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order.id().value());
  }

  private UUID reservationOfReplacement(Placed order) {
    return database.queryForObject(
        "SELECT reservation_id FROM orders.replacements WHERE order_id = ?", UUID.class, order.id().value());
  }

  private int replacementsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.replacements WHERE order_id = ?", Integer.class, order.id().value());
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
