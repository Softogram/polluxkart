package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The rules that the database keeps for the cash of orders in cash (#150), whatever the program does: each statement
 * is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. The
 * ids are those of docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
@IntegrationTest
class CashCollectionTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000150"));

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /**
   * T5: only an order in cash that reached its shopper, with its cash still to come, gets a record of its cash. The
   * delivered order that is refused here as collected had its payment status set by the table's owner.
   */
  @Test
  void onlyACashOrderAtItsShopperGetsARecord() {
    Placed online = walk().at(OrderStatus.DELIVERED, false, shopper(), ADMIN);
    Placed shipped = walk().at(OrderStatus.SHIPPED, true, shopper(), ADMIN);
    Placed sentBack = walk().at(OrderStatus.RTO, true, shopper(), ADMIN);
    Placed cancelled = walk().at(OrderStatus.CANCELLED, true, shopper(), ADMIN);

    for (Placed order : List.of(online, shipped, sentBack, cancelled)) {
      assertThatThrownBy(() -> record(order, UUID.randomUUID()))
          .as(order.number())
          .hasMessageContaining("cash_collections_of_delivered_cash_orders");
    }
    assertThat(rowsOf(online, shipped, sentBack, cancelled)).isZero();
    for (OrderStatus status : List.of(OrderStatus.DELIVERED, OrderStatus.RETURN_REQUESTED)) {
      Placed order = walk().at(status, true, shopper(), ADMIN);
      assertThat(record(order, UUID.randomUUID())).as(status.name()).isOne();
    }
    // Since #401 a return of an order in cash is accepted only once its cash is recorded, and then its cash is owed.
    Placed returned = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    assertThat(rowsOf(returned)).as("recorded before its return was accepted").isOne();
    assertThatThrownBy(() -> record(returned, UUID.randomUUID()))
        .hasMessageContaining("cash_collections_of_delivered_cash_orders");
  }

  /** T6: one record for each order, one for each key, and the running shop neither changes nor deletes one. */
  @Test
  void aRecordIsWrittenOnceAndStays() {
    Placed order = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    UUID key = UUID.randomUUID();
    assertThat(record(order, key)).isOne();

    assertThatThrownBy(() -> record(order, UUID.randomUUID())).hasMessageContaining("cash_collections_pkey");
    assertThatThrownBy(() -> record(other, key)).hasMessageContaining("cash_collections_key_once");
    for (String statement :
        List.of(
            "UPDATE orders.cash_collections SET collected_at = now() WHERE order_id = ?",
            "DELETE FROM orders.cash_collections WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(rowsOf(order, other)).isOne();
  }

  /**
   * T7: an order's cash becomes collected only with its record, and from COD_PENDING; once collected it stays so. The
   * table's owner meets the same rule.
   */
  @Test
  void thePaymentStatusFollowsTheRecord() {
    Placed order = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    assertThatThrownBy(() -> collect(order))
        .as("without its record")
        .hasMessageContaining("orders_cash_collected_as_recorded");
    assertThat(
            TableOwner.tries(
                "UPDATE orders.orders SET payment_status = 'COD_COLLECTED' WHERE id = '" + order.id().value() + "'"))
        .contains("orders_cash_collected_as_recorded");

    assertThat(record(order, UUID.randomUUID())).isOne();
    assertThat(collect(order)).isOne();

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.orders SET payment_status = 'COD_PENDING' WHERE id = ?", order.id().value()))
        .as("back to come")
        .hasMessageContaining("orders_cash_collected_as_recorded");
    assertThat(paymentOf(order)).isEqualTo("COD_COLLECTED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private int record(Placed order, UUID key) {
    return database.update(
        """
        INSERT INTO orders.cash_collections (order_id, collection_key, collected_by, collected_at)
        VALUES (?, ?, ?, now())
        """,
        order.id().value(),
        key,
        ADMIN.value());
  }

  private int collect(Placed order) {
    return database.update(
        "UPDATE orders.orders SET payment_status = 'COD_COLLECTED' WHERE id = ?", order.id().value());
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private int rowsOf(Placed... orders) {
    int rows = 0;
    for (Placed order : orders) {
      rows +=
          database.queryForObject(
              "SELECT count(*) FROM orders.cash_collections WHERE order_id = ?", Integer.class, order.id().value());
    }
    return rows;
  }
}
