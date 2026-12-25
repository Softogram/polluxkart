package com.polluxkart.order.internal.persistence;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.internal.LateDecision;
import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The payments that came when their order could no longer take them (#144), one row for each, by the attempt's id.
 * The database lets each row change only before its decision, its units only once, and its decision only once
 * (trigger {@code late_payments_decide_once}).
 */
@Repository
public class LatePaymentBook {

  private final JdbcClient database;

  LatePaymentBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * A late payment as it stands.
   *
   * @param reservation the units that it held, if any
   * @param decision what became of it, once decided
   */
  public record LatePayment(
      UUID payment, OrderId order, @Nullable ReservationId reservation, @Nullable LateDecision decision) {}

  /** Writes the row of the payment, which nobody claims yet. A repeat changes nothing. */
  public void open(UUID payment, OrderId order) {
    database
        .sql(
            """
            INSERT INTO orders.late_payments (payment_id, order_id, leased_until) VALUES (:payment, :order, '-infinity')
            ON CONFLICT (payment_id) DO NOTHING
            """)
        .param("payment", payment)
        .param("order", order.value())
        .update();
  }

  /**
   * Claims the payment until {@code until}, when it is not decided, and nobody else's claim lasts past {@code now}.
   *
   * @return whether this caller has the claim now
   */
  public boolean claim(UUID payment, Instant now, Instant until) {
    return database
            .sql(
                """
                UPDATE orders.late_payments SET leased_until = :until
                 WHERE payment_id = :payment AND decision IS NULL AND leased_until <= :now
                """)
            .param("payment", payment)
            .param("now", Timestamp.from(now))
            .param("until", Timestamp.from(until))
            .update()
        == 1;
  }

  /**
   * Gives the claim back at once, when the delivery that holds it until {@code until} failed, so that the next one
   * need not wait for its end. Another delivery's claim stays.
   */
  public void giveUp(UUID payment, Instant until) {
    database
        .sql(
            """
            UPDATE orders.late_payments SET leased_until = '-infinity'
             WHERE payment_id = :payment AND decision IS NULL AND leased_until = :until
            """)
        .param("payment", payment)
        .param("until", Timestamp.from(until))
        .update();
  }

  /**
   * The payments of the order that go back because the order was paid already. Each goes back by itself, before any
   * cancel can come, so a shopper's cancel neither asks for it again nor counts it (#137).
   */
  public Set<UUID> paidTwice(OrderId order) {
    return Set.copyOf(
        database
            .sql("SELECT payment_id FROM orders.late_payments WHERE order_id = :order AND decision = 'PAID_ALREADY'")
            .param("order", order.value())
            .query(UUID.class)
            .list());
  }

  /** The payment's row. Nothing when it has none. */
  public Optional<LatePayment> find(UUID payment) {
    return database
        .sql("SELECT payment_id, order_id, reservation_id, decision FROM orders.late_payments WHERE payment_id = :payment")
        .param("payment", payment)
        .query(
            (row, number) -> {
              UUID reservation = row.getObject("reservation_id", UUID.class);
              String decision = row.getString("decision");
              return new LatePayment(
                  row.getObject("payment_id", UUID.class),
                  new OrderId(row.getObject("order_id", UUID.class)),
                  reservation == null ? null : new ReservationId(reservation),
                  decision == null ? null : LateDecision.valueOf(decision));
            })
        .optional();
  }

  /**
   * Writes the units that the payment held, before anything else is done with them. The same units again change
   * nothing.
   *
   * @return false, and nothing written, when the row is decided, or names other units
   */
  public boolean heldStock(UUID payment, ReservationId reservation) {
    return database
            .sql(
                """
                UPDATE orders.late_payments SET reservation_id = :reservation
                 WHERE payment_id = :payment AND decision IS NULL
                   AND (reservation_id IS NULL OR reservation_id = :reservation)
                """)
            .param("payment", payment)
            .param("reservation", reservation.value())
            .update()
        == 1;
  }

  /**
   * Writes the decision, once. Call it in the transaction that holds the order, together with what it does to the
   * order.
   *
   * @return false, and nothing written, when the payment is decided already
   */
  public boolean decide(UUID payment, LateDecision decision, Instant at) {
    return database
            .sql(
                """
                UPDATE orders.late_payments SET decision = :decision, decided_at = :at
                 WHERE payment_id = :payment AND decision IS NULL
                """)
            .param("payment", payment)
            .param("decision", decision.name())
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }
}
