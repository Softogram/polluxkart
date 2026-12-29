package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The rules that the database keeps for the cash paid back of returned orders in cash (#402), whatever the program
 * does: each statement is sent as {@code pk_app}, the login of the running shop, straight to the database, and breaks
 * one rule only. The ids are those of docs/design/test/issue-402-cash-paid-back.md.
 */
@IntegrationTest
class CashPaybackTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000402"));

  private static final String UPI_ID = "shopper.402@okaxis";

  private static final String REFERENCE = "412345678901";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /**
   * T1: only a returned order in cash whose cash is owed gets a payback, and only of its whole total: not an order paid
   * online, nor one in cash that is delivered, waits for its return, or was cancelled.
   */
  @Test
  void onlyCashThatIsOwedIsPaidBackAndAllOfIt() {
    Placed online = walk().at(OrderStatus.RETURNED, false, shopper(), ADMIN);
    Placed delivered = walk().at(OrderStatus.DELIVERED, true, shopper(), ADMIN);
    Placed asked = walk().at(OrderStatus.RETURN_REQUESTED, true, shopper(), ADMIN);
    Placed cancelled = walk().at(OrderStatus.CANCELLED, true, shopper(), ADMIN);
    Placed owed = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    long total = totalOf(owed);

    for (Placed order : List.of(online, delivered, asked, cancelled)) {
      assertThatThrownBy(() -> byUpi(order, totalOf(order), UUID.randomUUID()))
          .as(order.number())
          .hasMessageContaining("cash_paybacks_of_owed_cash");
    }
    for (long amount : List.of(total - 1, total + 1, 0L)) {
      assertThatThrownBy(() -> byUpi(owed, amount, UUID.randomUUID()))
          .as("%d paise", amount)
          .hasMessageContaining("cash_paybacks_of_the_whole_cash");
    }
    assertThat(rowsOf(online, delivered, asked, cancelled, owed)).isZero();

    assertThat(byUpi(owed, total, UUID.randomUUID())).isOne();
  }

  /**
   * T2: a payback keeps only details in their form, and only those of its way: a UPI ID for UPI, and an account number
   * and IFSC for a bank transfer. The IFSC and the reference are in capitals, as the shop writes them.
   */
  @Test
  void onlyDetailsInTheirFormAndOfTheirWayAreKept() {
    Placed owed = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    long total = totalOf(owed);
    List<Refused> refused =
        List.of(
            new Refused("cash_paybacks_go_somewhere", "UPI", null, null, null, REFERENCE),
            new Refused("cash_paybacks_go_somewhere", "UPI", UPI_ID, "123456789012", null, REFERENCE),
            new Refused("cash_paybacks_go_somewhere", "BANK_TRANSFER", null, "123456789012", null, REFERENCE),
            new Refused("cash_paybacks_go_somewhere", "BANK_TRANSFER", UPI_ID, "123456789012", "SBIN0001234", REFERENCE),
            new Refused("cash_paybacks_way_known", "CHEQUE", null, "123456789012", "SBIN0001234", REFERENCE),
            new Refused("cash_paybacks_in_form", "UPI", "shopper.402", null, null, REFERENCE),
            new Refused("cash_paybacks_in_form", "UPI", UPI_ID, null, null, "4123-4567-8901"),
            new Refused("cash_paybacks_in_form", "UPI", UPI_ID, null, null, "sbin526363123456"),
            new Refused("cash_paybacks_in_form", "BANK_TRANSFER", null, "12345678", "SBIN0001234", REFERENCE),
            new Refused("cash_paybacks_in_form", "BANK_TRANSFER", null, "123456789012", "sbin0001234", REFERENCE),
            new Refused("cash_paybacks_in_form", "BANK_TRANSFER", null, "123456789012", "SBIN1001234", REFERENCE));

    for (Refused row : refused) {
      assertThatThrownBy(
              () -> insert(owed, total, row.way(), row.upiId(), row.account(), row.ifsc(), row.reference(), UUID.randomUUID()))
          .as("%s", row)
          .hasMessageContaining(row.rule());
    }

    assertThat(rowsOf(owed)).isZero();
    assertThat(insert(owed, total, "BANK_TRANSFER", null, "123456789012", "SBIN0001234", "SBIN526363123456", UUID.randomUUID()))
        .isOne();
  }

  /** T3: one payback for each order, one for each key, and the running shop neither changes what was sent nor deletes. */
  @Test
  void aPaybackIsWrittenOnceAndStays() {
    Placed order = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    Placed other = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    UUID key = UUID.randomUUID();
    assertThat(byUpi(order, totalOf(order), key)).isOne();

    assertThatThrownBy(() -> byUpi(order, totalOf(order), UUID.randomUUID())).hasMessageContaining("cash_paybacks_pkey");
    assertThatThrownBy(() -> byUpi(other, totalOf(other), key)).hasMessageContaining("cash_paybacks_key_once");
    for (String statement :
        List.of(
            "UPDATE orders.cash_paybacks SET amount_paise = amount_paise + 1 WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET reference = 'ABCDEF123456' WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET way = 'BANK_TRANSFER' WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET paid_back_at = now() WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET payback_key = gen_random_uuid() WHERE order_id = ?",
            "DELETE FROM orders.cash_paybacks WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(rowsOf(order, other)).isOne();
  }

  /**
   * T4: a payback changes once, from kept to forgotten: its three details empty and the moment of forgetting, together.
   * Anything less, another place, or a second forgetting is refused.
   */
  @Test
  void whereItWentIsForgottenOnceAndNothingElseChanges() {
    Placed order = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    assertThat(byUpi(order, totalOf(order), UUID.randomUUID())).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.cash_paybacks SET upi_id = NULL WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET forgotten_at = now() WHERE order_id = ?",
            "UPDATE orders.cash_paybacks SET upi_id = 'someone.else@okaxis' WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.id().value()))
          .as(statement)
          .hasMessageContaining("cash_paybacks_only_forget");
    }
    String forget =
        "UPDATE orders.cash_paybacks SET upi_id = NULL, account_number = NULL, ifsc = NULL, forgotten_at = now()"
            + " WHERE order_id = ?";
    assertThat(database.update(forget, order.id().value())).isOne();
    assertThatThrownBy(() -> database.update(forget, order.id().value()))
        .as("a second time")
        .hasMessageContaining("cash_paybacks_only_forget");
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.cash_paybacks SET upi_id = ? WHERE order_id = ?", UPI_ID, order.id().value()))
        .as("brought back")
        .hasMessageContaining("cash_paybacks_only_forget");
    assertThat(
            database.queryForObject(
                """
                SELECT way || ' ' || reference || ' ' || (upi_id IS NULL) || ' ' || (forgotten_at IS NOT NULL)
                  FROM orders.cash_paybacks WHERE order_id = ?
                """,
                String.class,
                order.id().value()))
        .isEqualTo("UPI " + REFERENCE + " true true");
  }

  /**
   * T4b: behind the rights of the running shop, a login that may change any column still meets the rule: nothing that
   * was sent changes, also while the details are forgotten in the same statement.
   */
  @Test
  void whatWasSentStaysAlsoForTheTablesOwner() {
    Placed order = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    assertThat(byUpi(order, totalOf(order), UUID.randomUUID())).isOne();
    String forget = "UPDATE orders.cash_paybacks SET upi_id = NULL, forgotten_at = now(), ";
    String which = " WHERE order_id = '" + order.id().value() + "'";

    for (String change :
        List.of(
            "amount_paise = amount_paise + 1",
            "way = 'BANK_TRANSFER'",
            "reference = 'ABCDEF123456'",
            "paid_back_by = gen_random_uuid()",
            "paid_back_at = now() - interval '1 day'",
            "payback_key = gen_random_uuid()")) {
      assertThat(TableOwner.tries(forget + change + which)).as(change).contains("cash_paybacks_only_forget");
    }
    assertThat(TableOwner.tries("UPDATE orders.cash_paybacks SET upi_id = NULL, forgotten_at = now()" + which))
        .as("forgetting alone")
        .isEmpty();
  }

  /** T5: the cash of an order becomes REFUNDED only with its payback, written first in the same transaction. */
  @Test
  void theCashIsRefundedOnlyWithItsPayback() {
    Placed order = walk().at(OrderStatus.RETURNED, true, shopper(), ADMIN);
    String refunded = "UPDATE orders.orders SET payment_status = 'REFUNDED' WHERE id = ?";

    assertThatThrownBy(() -> database.update(refunded, order.id().value()))
        .hasMessageContaining("orders_cash_paid_back_as_recorded");
    assertThat(paymentOf(order)).isEqualTo("REFUND_PENDING");

    assertThat(byUpi(order, totalOf(order), UUID.randomUUID())).isOne();
    assertThat(database.update(refunded, order.id().value())).isOne();
    assertThat(paymentOf(order)).isEqualTo("REFUNDED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** A row that breaks one rule, and the name of the rule. */
  private record Refused(
      String rule,
      String way,
      @Nullable String upiId,
      @Nullable String account,
      @Nullable String ifsc,
      String reference) {}

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private int byUpi(Placed order, long amount, UUID key) {
    return insert(order, amount, "UPI", UPI_ID, null, null, REFERENCE, key);
  }

  private int insert(
      Placed order,
      long amount,
      @Nullable String way,
      @Nullable String upiId,
      @Nullable String account,
      @Nullable String ifsc,
      @Nullable String reference,
      UUID key) {
    return database.update(
        """
        INSERT INTO orders.cash_paybacks
            (order_id, payback_key, amount_paise, way, upi_id, account_number, ifsc, reference, paid_back_by, paid_back_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
        """,
        order.id().value(),
        key,
        amount,
        way,
        upiId,
        account,
        ifsc,
        reference,
        ADMIN.value());
  }

  private long totalOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value()));
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private int rowsOf(Placed... orders) {
    return Arrays.stream(orders)
        .mapToInt(
            order ->
                Objects.requireNonNull(
                    database.queryForObject(
                        "SELECT count(*) FROM orders.cash_paybacks WHERE order_id = ?",
                        Integer.class,
                        order.id().value())))
        .sum();
  }
}
