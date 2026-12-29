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
 * The rules that the database keeps for an accepted return (#401), whatever the program does: each statement is sent
 * as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. The orders are
 * walked, with one line of one phone. The ids are those of docs/design/test/issue-401-accept-returns.md.
 */
@IntegrationTest
class ReturnAcceptTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000401"));

  private static final String NOTE = "Its screen is cracked.";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /** T1: an order whose return was not accepted has no rows of what came back. */
  @Test
  void onlyAReturnedOrderHasRows() {
    for (OrderStatus status : List.of(OrderStatus.DELIVERED, OrderStatus.RETURN_REQUESTED, OrderStatus.RTO)) {
      Placed order = walk().at(status, false, shopper(), ADMIN);

      assertThatThrownBy(() -> row(order, 1, 1))
          .as(status.name())
          .hasMessageContaining("returned_lines_of_an_order_returned");
      assertThat(rowsOf(order)).isZero();
    }
  }

  /**
   * T2: in the transaction of the move, units below 0 or above the line's quantity are refused, and so is a line that
   * the order does not have, and a line twice.
   */
  @Test
  void aRowHoldsAtMostTheUnitsOfItsLine() {
    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);

    assertThatThrownBy(() -> accept(order, NOTE, () -> row(order, 1, 2)))
        .hasMessageContaining("returned_lines_within_the_line");
    assertThatThrownBy(() -> accept(order, NOTE, () -> row(order, 1, -1)))
        .hasMessageContaining("returned_lines_within_the_line");
    assertThatThrownBy(() -> accept(order, NOTE, () -> row(order, 2, 1)))
        .hasMessageContaining("returned_lines_within_the_line");
    assertThatThrownBy(
            () ->
                accept(
                    order,
                    NOTE,
                    () -> {
                      row(order, 1, 1);
                      row(order, 2, 0);
                    }))
        .hasMessageContaining("returned_lines_of_an_item");
    assertThatThrownBy(
            () ->
                accept(
                    order,
                    NOTE,
                    () -> {
                      row(order, 1, 1);
                      row(order, 1, 1);
                    }))
        .hasMessageContaining("returned_lines_pkey");

    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");
    assertThat(rowsOf(order)).isZero();
  }

  /**
   * T3: when the transaction of a move to RETURNED ends, every line of its order has its row, and a unit written off
   * has a note that says why. A unit written off with its note, or every unit back without one, is allowed.
   */
  @Test
  void aMoveToReturnedNeedsWhatCameBackOfEachLine() {
    Placed order = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);

    assertThatThrownBy(() -> accept(order, NOTE, () -> {}))
        .hasStackTraceContaining("order_status_history_return_checked");
    assertThatThrownBy(() -> accept(order, null, () -> row(order, 1, 0)))
        .hasStackTraceContaining("order_status_history_return_checked");
    assertThat(statusOf(order)).isEqualTo("RETURN_REQUESTED");
    assertThat(rowsOf(order)).isZero();

    accept(order, NOTE, () -> row(order, 1, 0));

    assertThat(statusOf(order)).isEqualTo("RETURNED");
    assertThat(rowsOf(order)).isOne();
    Placed allBack = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);
    accept(allBack, null, () -> row(allBack, 1, 1));
    assertThat(statusOf(allBack)).isEqualTo("RETURNED");
  }

  /** T4: what came back stays as it was found: the running shop neither changes nor deletes a row. */
  @Test
  void aRowStaysAsItWasFound() {
    Placed order = walk().at(OrderStatus.RETURNED, false, shopper(), ADMIN);
    assertThat(rowsOf(order)).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.returned_lines SET units_back = 0 WHERE order_id = ?",
            "DELETE FROM orders.returned_lines WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(
            database.queryForObject(
                "SELECT units_back FROM orders.returned_lines WHERE order_id = ?", Integer.class, order.id().value()))
        .isOne();
  }

  /**
   * T5: an order in cash is returned exactly when its cash is owed or paid back. Its cash is owed only once collected,
   * and paid back only once owed and recorded (#402), and owed cash never becomes collected again.
   */
  @Test
  void aReturnedOrderInCashOwesItsCashAndNoOtherDoes() {
    Placed collected = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    ReturnedRows.collect(database, collected.id(), ADMIN.value());

    assertThatThrownBy(() -> accept(collected, null, () -> row(collected, 1, 1)))
        .as("returned, and its cash is not owed")
        .hasStackTraceContaining("orders_cash_owed_when_returned");
    assertThatThrownBy(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> payment(collected, "REFUND_PENDING")))
        .as("owed, and not returned")
        .hasStackTraceContaining("orders_cash_owed_when_returned");
    assertThatThrownBy(
            () ->
                accept(
                    collected,
                    null,
                    () -> {
                      row(collected, 1, 1);
                      payment(collected, "REFUNDED");
                    }))
        .as("paid back before it was owed")
        .hasMessageContaining("orders_cash_owed_as_collected");
    assertThat(statusOf(collected)).isEqualTo("RETURN_REQUESTED");
    assertThat(paymentOf(collected)).isEqualTo("COD_COLLECTED");

    Placed pending = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    assertThatThrownBy(
            () ->
                accept(
                    pending,
                    null,
                    () -> {
                      row(pending, 1, 1);
                      payment(pending, "REFUND_PENDING");
                    }))
        .as("owed, and never collected")
        .hasMessageContaining("orders_cash_owed_as_collected");
    assertThat(paymentOf(pending)).isEqualTo("COD_PENDING");

    accept(
        collected,
        null,
        () -> {
          row(collected, 1, 1);
          payment(collected, "REFUND_PENDING");
        });

    assertThat(statusOf(collected)).isEqualTo("RETURNED");
    assertThat(paymentOf(collected)).isEqualTo("REFUND_PENDING");
    assertThatThrownBy(() -> payment(collected, "COD_COLLECTED"))
        .as("owed cash is never collected again")
        .hasMessageContaining("orders_cash_collected_as_recorded");
    assertThatThrownBy(() -> payment(collected, "REFUNDED"))
        .as("paid back only as #402 records it")
        .hasMessageContaining("orders_cash_paid_back_as_recorded");
    assertThat(paymentOf(collected)).isEqualTo("REFUND_PENDING");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  /** A return accepted by an admin, as a row of its history, and then these statements, in one transaction. */
  private void accept(Placed order, @Nullable String note, Runnable rows) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              database.update(
                  """
                  INSERT INTO orders.order_status_history
                      (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
                  VALUES (?, 'RETURN_REQUESTED', 'RETURNED', 'ADMIN', ?, ?, ?, ?)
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
        "INSERT INTO orders.returned_lines (order_id, position, units_back) VALUES (?, ?, ?)",
        order.id().value(),
        position,
        unitsBack);
  }

  private void payment(Placed order, String status) {
    database.update("UPDATE orders.orders SET payment_status = ? WHERE id = ?", status, order.id().value());
  }

  private int rowsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.returned_lines WHERE order_id = ?", Integer.class, order.id().value());
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
