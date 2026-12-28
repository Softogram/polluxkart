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
 * The rules that the database keeps for what came back of an order (#152), whatever the program does: each statement
 * is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. The
 * orders are walked, with one line of one phone. The ids are those of docs/design/test/issue-152-returned-to-origin.md.
 */
@IntegrationTest
class SentBackTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000152"));

  private static final String NOTE = "Its screen is cracked.";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /** T1: an order that did not come back has no rows of what came back. */
  @Test
  void onlyAnOrderThatCameBackHasRows() {
    for (OrderStatus status : List.of(OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
      Placed order = walk().at(status, true, shopper(), ADMIN);

      assertThatThrownBy(() -> row(order, 1, 1))
          .as(status.name())
          .hasMessageContaining("sent_back_lines_of_an_order_back");
      assertThat(rowsOf(order)).isZero();
    }
  }

  /**
   * T2: in the transaction of the move, units below 0 or above the line's quantity are refused, and so is a line that
   * the order does not have.
   */
  @Test
  void aRowHoldsAtMostTheUnitsOfItsLine() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);

    assertThatThrownBy(() -> sendBack(order, NOTE, () -> row(order, 1, 2)))
        .hasMessageContaining("sent_back_lines_within_the_line");
    assertThatThrownBy(() -> sendBack(order, NOTE, () -> row(order, 1, -1)))
        .hasMessageContaining("sent_back_lines_within_the_line");
    assertThatThrownBy(() -> sendBack(order, NOTE, () -> row(order, 2, 1)))
        .hasMessageContaining("sent_back_lines_within_the_line");
    assertThatThrownBy(
            () ->
                sendBack(
                    order,
                    NOTE,
                    () -> {
                      row(order, 1, 1);
                      row(order, 2, 0);
                    }))
        .hasMessageContaining("sent_back_lines_of_an_item");
    assertThatThrownBy(
            () ->
                sendBack(
                    order,
                    NOTE,
                    () -> {
                      row(order, 1, 1);
                      row(order, 1, 1);
                    }))
        .hasMessageContaining("sent_back_lines_pkey");

    assertThat(statusOf(order)).isEqualTo("SHIPPED");
    assertThat(rowsOf(order)).isZero();
  }

  /**
   * T3: when the transaction of a move to RTO ends, every line of its order has its row, and a unit written off has a
   * note that says why. A unit written off with its note, or every unit back without one, is allowed.
   */
  @Test
  void aMoveToRtoNeedsWhatCameBackOfEachLine() {
    Placed order = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);

    assertThatThrownBy(() -> sendBack(order, NOTE, () -> {}))
        .hasStackTraceContaining("order_status_history_sent_back_checked");
    assertThatThrownBy(() -> sendBack(order, null, () -> row(order, 1, 0)))
        .hasStackTraceContaining("order_status_history_sent_back_checked");
    assertThat(statusOf(order)).isEqualTo("SHIPPED");
    assertThat(rowsOf(order)).isZero();

    sendBack(order, NOTE, () -> row(order, 1, 0));

    assertThat(statusOf(order)).isEqualTo("RTO");
    assertThat(rowsOf(order)).isOne();
    Placed allBack = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    sendBack(allBack, null, () -> row(allBack, 1, 1));
    assertThat(statusOf(allBack)).isEqualTo("RTO");
  }

  /** T4: what came back stays as it was found: the running shop neither changes nor deletes a row. */
  @Test
  void aRowStaysAsItWasFound() {
    Placed order = walk().at(OrderStatus.RTO, true, shopper(), ADMIN);
    assertThat(rowsOf(order)).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.sent_back_lines SET units_back = 0 WHERE order_id = ?",
            "DELETE FROM orders.sent_back_lines WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(
            database.queryForObject(
                "SELECT units_back FROM orders.sent_back_lines WHERE order_id = ?", Integer.class, order.id().value()))
        .isOne();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  /** A move of a shipped order to RTO by an admin, as a row of its history, and then these rows, in one transaction. */
  private void sendBack(Placed order, @Nullable String note, Runnable rows) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              database.update(
                  """
                  INSERT INTO orders.order_status_history
                      (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
                  VALUES (?, 'SHIPPED', 'RTO', 'ADMIN', ?, ?, ?, ?)
                  """,
                  order.id().value(),
                  ADMIN.value(),
                  note,
                  UUID.randomUUID(),
                  Timestamp.from(Instant.now()));
              rows.run();
            });
  }

  private void row(Placed order, int position, int unitsBack) {
    database.update(
        "INSERT INTO orders.sent_back_lines (order_id, position, units_back) VALUES (?, ?, ?)",
        order.id().value(),
        position,
        unitsBack);
  }

  private int rowsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.sent_back_lines WHERE order_id = ?", Integer.class, order.id().value());
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
