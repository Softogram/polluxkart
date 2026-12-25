package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The rules that the database keeps for late payments (#144), whatever the program does: each statement is sent as
 * {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. The ids are
 * those of docs/design/test/issue-144-late-payment-capture.md.
 */
@IntegrationTest
class LatePaymentTablesTest {

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private LatePaymentBook book;

  private UUID order;
  private UUID payment;

  @BeforeEach
  void anOrderThatWaitsAndALatePaymentOfIt() {
    order = walk().placedHolding(new UserId(UUID.randomUUID()), UUID.randomUUID(), UUID.randomUUID()).id().value();
    payment = UUID.randomUUID();
    open(payment);
  }

  /** D1: one row for each payment. */
  @Test
  void aPaymentHasOneRow() {
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO orders.late_payments (payment_id, order_id, leased_until) VALUES (?, ?, now())",
                    payment,
                    order))
        .hasMessageContaining("late_payments_pkey");
  }

  /** D2: a decision, its units and its claim change only once, and only before the decision. */
  @Test
  void aDecisionIsWrittenOnce() {
    UUID units = UUID.randomUUID();
    assertThat(database.update("UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?", units, payment))
        .isOne();
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?",
                    UUID.randomUUID(),
                    payment))
        .hasMessageContaining("late_payments_decide_once");
    assertThat(decide(payment, "OUT_OF_STOCK")).isOne();

    for (String statement :
        List.of(
            "UPDATE orders.late_payments SET decision = 'CANCELLED_FIRST' WHERE payment_id = ?",
            "UPDATE orders.late_payments SET decided_at = now() WHERE payment_id = ?",
            "UPDATE orders.late_payments SET leased_until = now() WHERE payment_id = ?",
            "UPDATE orders.late_payments SET reservation_id = NULL WHERE payment_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, payment))
          .as(statement)
          .hasMessageContaining("late_payments_decide_once");
    }
    assertThatThrownBy(
            () -> database.update("UPDATE orders.late_payments SET order_id = order_id WHERE payment_id = ?", payment))
        .hasMessageContaining("permission denied");
  }

  /** D3: a payment that is kept holds units, and an order keeps one payment at most. */
  @Test
  void aKeptPaymentHoldsUnitsAndAnOrderKeepsOne() {
    assertThatThrownBy(() -> decide(payment, "CAME_BACK")).hasMessageContaining("late_payments_kept_with_stock");
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.late_payments SET decision = 'SOMETHING', decided_at = now() WHERE payment_id = ?",
                    payment))
        .hasMessageContaining("late_payments_decision_known");
    assertThatThrownBy(
            () -> database.update("UPDATE orders.late_payments SET decision = 'PAID_ALREADY' WHERE payment_id = ?", payment))
        .hasMessageContaining("late_payments_decided_when");

    database.update(
        "UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?", UUID.randomUUID(), payment);
    assertThat(decide(payment, "HELD_AGAIN")).isOne();
    UUID second = UUID.randomUUID();
    open(second);
    database.update("UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?", UUID.randomUUID(), second);
    assertThatThrownBy(() -> decide(second, "CAME_BACK")).hasMessageContaining("late_payments_keep_one");
    assertThat(decide(second, "PAID_ALREADY")).isOne();
  }

  /** D4: the shop never forgets a late payment. */
  @Test
  void aLatePaymentIsNeverDeleted() {
    assertThatThrownBy(() -> database.update("DELETE FROM orders.late_payments WHERE payment_id = ?", payment))
        .hasMessageContaining("permission denied");
  }

  /**
   * D5: an order holds new units only those of a decision of it that keeps the payment, with its money taken, while it
   * waited or was cancelled.
   */
  @Test
  void anOrderHoldsOnlyTheUnitsOfAKeptPayment() {
    UUID units = UUID.randomUUID();
    String revive = "UPDATE orders.orders SET reservation_id = ?, payment_status = 'CAPTURED' WHERE id = ?";

    assertThatThrownBy(() -> database.update(revive, units, order))
        .as("no decision names them")
        .hasMessageContaining("orders_reservation_follows_a_late_payment");

    database.update("UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?", units, payment);
    decide(payment, "OUT_OF_STOCK");
    assertThatThrownBy(() -> database.update(revive, units, order))
        .as("a decision that gives the payment back")
        .hasMessageContaining("orders_reservation_follows_a_late_payment");

    UUID kept = UUID.randomUUID();
    UUID keptUnits = UUID.randomUUID();
    open(kept);
    database.update("UPDATE orders.late_payments SET reservation_id = ? WHERE payment_id = ?", keptUnits, kept);
    decide(kept, "HELD_AGAIN");
    assertThatThrownBy(() -> database.update("UPDATE orders.orders SET reservation_id = ? WHERE id = ?", keptUnits, order))
        .as("its money not taken")
        .hasMessageContaining("orders_reservation_follows_a_late_payment");
    assertThatThrownBy(() -> database.update(revive, UUID.randomUUID(), order))
        .as("other units")
        .hasMessageContaining("orders_reservation_follows_a_late_payment");

    assertThat(database.update(revive, keptUnits, order)).isOne();
    assertThat(database.queryForObject("SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order))
        .isEqualTo(keptUnits);
  }

  /** D5: an order that is confirmed never holds other units, also with a decision that names them. */
  @Test
  void aConfirmedOrderKeepsItsUnits() {
    OrderWalk walk = walk();
    Placed waiting = walk.placedHolding(new UserId(UUID.randomUUID()), UUID.randomUUID(), UUID.randomUUID());
    Placed confirmed = walk.walked(waiting, OrderStatus.CONFIRMED, false, new UserId(UUID.randomUUID()));
    UUID kept = UUID.randomUUID();
    UUID units = UUID.randomUUID();
    database.update(
        "INSERT INTO orders.late_payments (payment_id, order_id, leased_until, reservation_id) VALUES (?, ?, now(), ?)",
        kept,
        confirmed.id().value(),
        units);
    decide(kept, "CAME_BACK");

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE orders.orders SET reservation_id = ?, payment_status = 'CAPTURED' WHERE id = ?",
                    units,
                    confirmed.id().value()))
        .hasMessageContaining("orders_reservation_follows_a_late_payment");
  }

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  /**
   * D6: one delivery at a time holds the claim on a payment, and a delivery whose claim ran out, and which fails after,
   * gives back nothing of the claim of the delivery after it.
   */
  @Test
  void aClaimThatRanOutGivesBackNothingOfTheNext() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant first = now.plusSeconds(1);
    Instant later = now.plusSeconds(2);
    Instant second = later.plus(LatePayments.LEASE);

    assertThat(book.claim(payment, now, first)).isTrue();
    assertThat(book.claim(payment, now, second)).as("while the first holds it").isFalse();
    assertThat(book.claim(payment, later, second)).as("once the first ran out").isTrue();
    book.giveUp(payment, first);
    assertThat(leasedUntil()).as("the first gave back nothing").isEqualTo(second);
    assertThat(book.claim(payment, later, later.plus(LatePayments.LEASE))).isFalse();

    book.giveUp(payment, second);
    assertThat(book.claim(payment, later, later.plus(LatePayments.LEASE))).as("given back").isTrue();
  }

  private Instant leasedUntil() {
    return database
        .queryForObject("SELECT leased_until FROM orders.late_payments WHERE payment_id = ?", Timestamp.class, payment)
        .toInstant();
  }

  private void open(UUID late) {
    database.update(
        "INSERT INTO orders.late_payments (payment_id, order_id, leased_until) VALUES (?, ?, '-infinity')", late, order);
  }

  private int decide(UUID late, String decision) {
    return database.update(
        "UPDATE orders.late_payments SET decision = ?, decided_at = now() WHERE payment_id = ?", decision, late);
  }
}
