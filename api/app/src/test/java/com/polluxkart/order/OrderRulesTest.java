package com.polluxkart.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for orders, whatever the program does: each statement is sent as {@code pk_app},
 * the login of the running shop, straight to the database, and breaks one rule only. The base order is one phone at
 * Rs 29,999 and 18% inside Uttar Pradesh, which adds up to the paisa. The ids are those of the test plan.
 */
@IntegrationTest
class OrderRulesTest {

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Map<String, Object> order;
  private Map<String, Object> line;

  @BeforeEach
  void anOrderThatAddsUp() {
    UUID id = UUID.randomUUID();
    order = new LinkedHashMap<>();
    order.put("id", id);
    order.put("number", "PK2612-" + (10_000_000 + (int) (Math.random() * 89_999_999)));
    order.put("user_id", UUID.randomUUID());
    order.put("status", "PENDING_PAYMENT");
    order.put("payment_method", "ONLINE");
    order.put("payment_status", "AWAITING");
    order.put("reservation_id", UUID.randomUUID());
    order.put("units", 1);
    order.put("goods_paise", 2_999_900L);
    order.put("discount_paise", 0L);
    order.put("delivery_fee_paise", 0L);
    order.put("delivery_taxable_paise", 0L);
    order.put("delivery_cgst_paise", 0L);
    order.put("delivery_sgst_paise", 0L);
    order.put("delivery_igst_paise", 0L);
    order.put("total_paise", 2_999_900L);
    order.put("taxable_paise", 2_542_288L);
    order.put("cgst_paise", 228_806L);
    order.put("sgst_paise", 228_806L);
    order.put("igst_paise", 0L);
    order.put("supply", "WITHIN_STATE");
    order.put("place_of_supply", "UTTAR_PRADESH");
    order.put("shop_state", "UTTAR_PRADESH");
    order.put("deliver_to", "Priya Sharma");
    order.put("phone", "9876543210");
    order.put("line1", "Flat 4B, Lotus Apartments");
    order.put("city", "Lucknow");
    order.put("state", "UTTAR_PRADESH");
    order.put("pincode", "226001");
    order.put("district", "Lucknow");
    order.put("fewest_days", 2);
    order.put("most_days", 4);
    order.put("placed_at", Timestamp.from(Instant.now()));
    line = new LinkedHashMap<>();
    line.put("order_id", id);
    line.put("position", 1);
    line.put("sku_id", UUID.randomUUID());
    line.put("slug", "galaxy-a56");
    line.put("name", "Galaxy A56");
    line.put("brand", "Samsung");
    line.put("choices", "Black");
    line.put("hsn_code", "8517");
    line.put("gst_rate_bps", 1800);
    line.put("mrp_paise", 3_499_900L);
    line.put("unit_price_paise", 2_999_900L);
    line.put("quantity", 1);
    line.put("amount_paise", 2_999_900L);
    line.put("discount_paise", 0L);
    line.put("taxable_paise", 2_542_288L);
    line.put("cgst_paise", 228_806L);
    line.put("sgst_paise", 228_806L);
    line.put("igst_paise", 0L);
  }

  @Test
  void theBaseOrderIsAccepted() {
    saved();

    assertThat(database.queryForObject("SELECT count(*) FROM orders.orders WHERE id = ?", Integer.class, order.get("id")))
        .isEqualTo(1);
  }

  /** They come from the shop's name, which changes before launch (#353). */
  @Test
  void theNumberOfAnOrderMayBeginWithAnyTwoLetters() {
    order.put("number", order.get("number").toString().replaceFirst("^..", "VB"));
    saved();
  }

  /** T1: the sums of an order. */
  @Test
  void anOrderWhoseSumsDoNotAddUpIsRefused() {
    assertThat(refusal(order(Map.of("total_paise", 2_999_901L, "taxable_paise", 2_542_289L)), line))
        .contains("orders_total_adds_up");
    assertThat(refusal(order(Map.of("taxable_paise", 2_542_289L)), line)).contains("orders_tax_adds_up");
    assertThat(refusal(order(Map.of("delivery_taxable_paise", 1L)), line)).contains("orders_delivery_fee_adds_up");
    assertThat(refusal(order(Map.of("igst_paise", 1L, "cgst_paise", 228_805L)), line))
        .as("IGST inside one state")
        .contains("orders_tax_fits_supply");
    assertThat(refusal(order(Map.of("supply", "BETWEEN_STATES")), line))
        .as("CGST and SGST between two states")
        .contains("orders_tax_fits_supply");
    assertThat(refusal(order(Map.of("fewest_days", 5)), line)).contains("orders_days_range");
  }

  /** T2: the sums of a line. */
  @Test
  void aLineWhoseSumsDoNotAddUpIsRefused() {
    assertThat(refusal(order, line(Map.of("amount_paise", 2_999_901L, "taxable_paise", 2_542_289L))))
        .contains("order_items_amount_adds_up");
    assertThat(refusal(order, line(Map.of("mrp_paise", 2_999_899L)))).contains("order_items_price_within_mrp");
    assertThat(refusal(order, line(Map.of("discount_paise", 3_000_000L))))
        .contains("order_items_discount_within_amount");
    assertThat(refusal(order, line(Map.of("cgst_paise", 228_807L)))).contains("order_items_tax_adds_up");
    assertThat(refusal(order, line(Map.of("igst_paise", 1L, "cgst_paise", 228_805L))))
        .contains("order_items_one_kind_of_gst");
    assertThat(
            refusal(
                order,
                line(Map.of("quantity", 0, "amount_paise", 0L, "taxable_paise", 0L, "cgst_paise", 0L, "sgst_paise", 0L))))
        .contains("order_items_quantity_range");
    assertThat(
            refusal(
                order,
                line(
                    Map.of(
                        "quantity", 11, "amount_paise", 32_998_900L, "taxable_paise", 32_998_900L, "cgst_paise", 0L,
                        "sgst_paise", 0L))))
        .contains("order_items_quantity_range");
    assertThat(refusal(order, line(Map.of("gst_rate_bps", 4001)))).contains("order_items_gst_rate_range");
    assertThat(refusal(order, line(Map.of("hsn_code", "851")))).contains("order_items_hsn_code_form");
  }

  /** T3: an order and its lines, together, when the transaction ends. */
  @Test
  void anOrderThatDoesNotAddUpToItsLinesIsRefusedAtTheEnd() {
    assertThat(refusal(order)).as("no line").contains("orders_add_up");
    assertThat(refusal(order, line(Map.of("taxable_paise", 2_542_287L, "cgst_paise", 228_807L))))
        .as("a paisa of CGST more in the lines than in the order")
        .contains("orders_add_up");
    assertThat(refusal(order(Map.of("units", 2)), line)).as("units").contains("orders_add_up");
    assertThat(database.queryForObject("SELECT count(*) FROM orders.orders WHERE id = ?", Integer.class, order.get("id")))
        .isZero();
  }

  /** T3: a line added later to an order that is saved, when its own transaction ends. */
  @Test
  void aLineAddedToASavedOrderIsRefusedAtTheEnd() {
    saved();

    assertThat(refusal(() -> insert("orders.order_items", line(Map.of("position", 2, "sku_id", UUID.randomUUID())))))
        .contains("orders_add_up");
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM orders.order_items WHERE order_id = ?", Integer.class, order.get("id")))
        .isEqualTo(1);
  }

  /**
   * T4: what was sold is never changed or deleted by the shop, nor its status, which changes only by a row of its
   * history (#146). Its payment status is the shop's to change.
   */
  @Test
  void theShopMayChangeOnlyThePaymentStatusOfAnOrderAndDeletesNothing() {
    saved();
    Object id = order.get("id");

    for (String statement :
        List.of(
            "UPDATE orders.orders SET status = 'CANCELLED' WHERE id = ?",
            "UPDATE orders.orders SET version = version + 1 WHERE id = ?",
            "UPDATE orders.orders SET total_paise = total_paise WHERE id = ?",
            "UPDATE orders.orders SET line1 = 'Somewhere else' WHERE id = ?",
            "UPDATE orders.order_items SET quantity = quantity WHERE order_id = ?",
            "UPDATE orders.order_status_history SET to_status = 'CONFIRMED' WHERE order_id = ?",
            "DELETE FROM orders.order_status_history WHERE order_id = ?",
            "DELETE FROM orders.order_items WHERE order_id = ?",
            "DELETE FROM orders.orders WHERE id = ?")) {
      assertThatThrownBy(() -> database.update(statement, id))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(database.update("UPDATE orders.orders SET payment_status = 'FAILED' WHERE id = ?", id)).isEqualTo(1);
  }

  /** T5: an attempt that placed its order never changes again, not even for the owner of the table. */
  @Test
  void aPlacedAttemptStaysAsItIs() {
    UUID user = UUID.randomUUID();
    UUID key = UUID.randomUUID();
    database.update(
        """
        INSERT INTO orders.attempts (user_id, idempotency_key, fingerprint, state, started_at)
        VALUES (?, ?, repeat('a', 64), 'PLACED', now())
        """,
        user,
        key);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.attempts SET state = 'PLACING' WHERE user_id = ? AND idempotency_key = ?", user, key))
        .hasMessageContaining("attempts_placed_stays");
    assertThatThrownBy(
            () -> database.update("UPDATE orders.attempts SET fingerprint = repeat('b', 64) WHERE user_id = ?", user))
        .as("the fingerprint is the shop's to change by no one")
        .hasMessageContaining("permission denied");
    assertThatThrownBy(() -> database.update("DELETE FROM orders.attempts WHERE user_id = ?", user))
        .hasMessageContaining("permission denied");
    assertThat(TableOwner.tries("UPDATE orders.attempts SET order_id = gen_random_uuid() WHERE user_id = '" + user + "'"))
        .contains("attempts_placed_stays");
  }

  /** T6: names that the shop does not know, and numbers in another form. */
  @Test
  void anUnknownNameOrANumberInAnotherFormIsRefused() {
    assertThat(refusal(order(Map.of("status", "SHIPPING")), line)).contains("orders_status_known");
    assertThat(refusal(order(Map.of("payment_method", "UPI")), line)).contains("orders_payment_method_known");
    assertThat(refusal(order(Map.of("payment_status", "COD_PENDING")), line))
        .as("cash that an online order never collects")
        .contains("orders_status_fits_payment");
    for (String number : List.of("PK-1", "PK2612-0042", "2612-00042", "P2612-00042", "PKX2612-00042", "pk2612-00042")) {
      assertThat(refusal(order(Map.of("number", number)), line)).as(number).contains("orders_number_form");
    }
    assertThat(refusal(order(Map.of("pincode", "022600")), line)).contains("orders_pincode_form");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.attempts (user_id, idempotency_key, fingerprint, state, started_at)"
                        + " VALUES (gen_random_uuid(), gen_random_uuid(), repeat('a', 64), 'DONE', now())"))
        .hasMessageContaining("attempts_state_known");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.attempts (user_id, idempotency_key, fingerprint, state, started_at)"
                        + " VALUES (gen_random_uuid(), gen_random_uuid(), 'not a hash', 'PLACING', now())"))
        .hasMessageContaining("attempts_fingerprint_form");
    saved();
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.order_status_history (order_id, to_status, actor, at) VALUES (?, 'PENDING_PAYMENT', 'ROBOT', now())",
                    order.get("id")))
        .hasMessageContaining("order_status_history_actor_known");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.order_status_history (order_id, to_status, actor, at) VALUES (?, 'PENDING_PAYMENT', 'ADMIN', now())",
                    order.get("id")))
        .as("an admin is always named")
        .hasMessageContaining("order_status_history_actor_named");
  }

  // Helpers.

  private Map<String, Object> order(Map<String, Object> changes) {
    var changed = new LinkedHashMap<>(order);
    changed.putAll(changes);
    return changed;
  }

  private Map<String, Object> line(Map<String, Object> changes) {
    var changed = new LinkedHashMap<>(line);
    changed.putAll(changes);
    return changed;
  }

  private void saved() {
    assertThat(refusal(order, line)).isEmpty();
  }

  /**
   * Writes the order, its lines and the first row of its history in one transaction, as placing an order does.
   * Returns what the database said when it refused, or nothing.
   */
  @SafeVarargs
  private String refusal(Map<String, Object> theOrder, Map<String, Object>... lines) {
    return refusal(
        () -> {
          insert("orders.orders", theOrder);
          for (Map<String, Object> each : lines) {
            insert("orders.order_items", each);
          }
          database.update(
              "INSERT INTO orders.order_status_history (order_id, to_status, actor, actor_id, at) VALUES (?, ?, 'SHOPPER', ?, now())",
              theOrder.get("id"),
              theOrder.get("status"),
              theOrder.get("user_id"));
        });
  }

  /** Runs the statements in one transaction. Returns what the database said when it refused, or nothing. */
  private String refusal(Runnable statements) {
    try {
      new TransactionTemplate(transactions).executeWithoutResult(status -> statements.run());
      return "";
    } catch (RuntimeException refused) {
      var messages = new StringBuilder();
      for (Throwable cause = refused; cause != null; cause = cause.getCause()) {
        messages.append(cause.getMessage()).append('\n');
      }
      return messages.toString();
    }
  }

  private void insert(String table, Map<String, Object> row) {
    String columns = String.join(", ", row.keySet());
    String places = row.keySet().stream().map(column -> "?").collect(Collectors.joining(", "));
    database.update("INSERT INTO " + table + " (" + columns + ") VALUES (" + places + ")", row.values().toArray());
  }
}
