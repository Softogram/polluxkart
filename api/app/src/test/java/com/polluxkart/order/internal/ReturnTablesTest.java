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
 * The rules that the database keeps for returns asked for (#151), whatever the program does: each statement is sent as
 * {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. The orders are
 * walked, with one line of one phone. The ids are those of docs/design/test/issue-151-returns.md.
 */
@IntegrationTest
class ReturnTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000151"));

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /** T1: a return asked for has its reason when its transaction ends, one of the three, and only one. */
  @Test
  void aReturnAskedForHasOneKnownReason() {
    Placed order = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);

    assertThatThrownBy(() -> ask(order, "ADMIN", move -> {}))
        .hasStackTraceContaining("order_status_history_return_asked_why");
    assertThatThrownBy(() -> ask(order, "ADMIN", move -> reason(move, order, "CHANGED_MIND")))
        .hasMessageContaining("return_requests_reason_known");
    assertThatThrownBy(
            () ->
                ask(
                    order,
                    "ADMIN",
                    move -> {
                      reason(move, order, "DAMAGED");
                      reason(move, order, "FAULTY");
                    }))
        .hasMessageContaining("return_requests_pkey");
    assertThat(statusOf(order)).isEqualTo("DELIVERED");
    assertThat(rowsOf(order)).isZero();

    ask(order, "ADMIN", move -> reason(move, order, "WRONG_ITEM"));

    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");
    assertThat(database.queryForList("SELECT reason FROM orders.return_requests WHERE order_id = ?", String.class, order.id().value()))
        .containsExactly("WRONG_ITEM");
  }

  /**
   * T2: a reason belongs to a move of its own order to RETURN_REQUESTED: not to another move of it, not to another
   * order's request, and never to a move that is not there.
   */
  @Test
  void aReasonBelongsToItsOwnRequest() {
    Placed order = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    UUID delivery =
        database.queryForObject(
            "SELECT id FROM orders.order_status_history WHERE order_id = ? AND to_status = 'DELIVERED'",
            UUID.class,
            order.id().value());
    UUID othersRequest =
        database.queryForObject(
            "SELECT id FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RETURN_REQUESTED'",
            UUID.class,
            other.id().value());

    assertThatThrownBy(() -> reason(delivery, order, "DAMAGED")).hasMessageContaining("return_requests_of_a_request");
    assertThatThrownBy(() -> ask(order, "ADMIN", move -> reason(othersRequest, order, "DAMAGED")))
        .hasMessageContaining("return_requests_of_a_request");
    assertThatThrownBy(() -> reason(UUID.randomUUID(), order, "DAMAGED")).hasMessageContaining("return_requests_of_a_request");

    assertThat(rowsOf(order)).isZero();
    assertThat(statusOf(order)).isEqualTo("DELIVERED");
  }

  /** T3: at launch the shopper asks the shop, and only an admin records a return asked for: the table of moves says so. */
  @Test
  void onlyAnAdminRecordsAReturnAskedFor() {
    Placed order = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);

    assertThatThrownBy(() -> ask(order, "SHOPPER", move -> reason(move, order, "DAMAGED")))
        .hasMessageContaining("order_status_history_move_allowed");
    assertThat(statusOf(order)).isEqualTo("DELIVERED");
    assertThat(
            database.queryForList(
                "SELECT actor FROM orders.status_moves WHERE from_status = 'DELIVERED' AND to_status = 'RETURN_REQUESTED'",
                String.class))
        .containsExactly("ADMIN");
  }

  /** T4: a reason stays as it was given: the running shop neither changes nor deletes a row. */
  @Test
  void aReasonStaysAsItWasGiven() {
    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    assertThat(rowsOf(order)).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.return_requests SET reason = 'FAULTY' WHERE order_id = ?",
            "DELETE FROM orders.return_requests WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(database.queryForObject("SELECT reason FROM orders.return_requests WHERE order_id = ?", String.class, order.id().value()))
        .isEqualTo("DAMAGED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  /** What to write in the transaction of the move, given the id of its row. */
  @FunctionalInterface
  private interface Rows {
    void write(UUID move);
  }

  /** A move of a delivered order to RETURN_REQUESTED, as a row of its history, and then these rows, in one transaction. */
  private void ask(Placed order, String actor, Rows rows) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              UUID move =
                  database.queryForObject(
                      """
                      INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, move_key, at)
                      VALUES (?, 'DELIVERED', 'RETURN_REQUESTED', ?, ?, ?, ?) RETURNING id
                      """,
                      UUID.class,
                      order.id().value(),
                      actor,
                      actor.equals("SHOPPER") ? order.shopper().value() : ADMIN.value(),
                      UUID.randomUUID(),
                      Timestamp.from(Instant.now()));
              rows.write(move);
            });
  }

  private void reason(UUID move, Placed order, String reason) {
    database.update(
        "INSERT INTO orders.return_requests (move_id, order_id, reason) VALUES (?, ?, ?)",
        move,
        order.id().value(),
        reason);
  }

  private int rowsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.return_requests WHERE order_id = ?", Integer.class, order.id().value());
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
