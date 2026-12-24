package com.polluxkart.payment.internal.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Razorpay's messages to the shop (#140), each kept once as it came. Two unique rules keep a repeat out: Razorpay's
 * event id, and the hash of the bytes that the database works out itself. What came never changes, and what became
 * of it is written once.
 */
@Repository
public class PaymentEvents {

  /** What became of a message. Empty while the listener is at work. */
  public enum Outcome {
    /** Its payment went to the one method that settles payments. */
    SETTLED,
    /** No attempt of the shop has its Razorpay order. */
    NOT_OURS,
    /** The shop does not act on this event. */
    KEPT,
    /** Signed, but not what Razorpay documents. */
    UNREADABLE
  }

  /** A message as it came. */
  public record NewEvent(
      @Nullable String razorpayEventId,
      @Nullable String event,
      byte[] body,
      @Nullable String razorpayPaymentId,
      @Nullable String razorpayOrderId,
      @Nullable String razorpayRefundId,
      Instant receivedAt,
      @Nullable Outcome outcome) {}

  /** A message as it is kept, without its bytes. */
  public record KeptEvent(
      UUID id,
      @Nullable String razorpayEventId,
      @Nullable String event,
      @Nullable String razorpayPaymentId,
      @Nullable String razorpayOrderId,
      @Nullable String razorpayRefundId,
      Instant receivedAt,
      @Nullable Outcome outcome) {}

  /** One message about a payment of these orders, with the attempt that it is about. */
  public record EventOfAttempt(UUID orderId, int attempt, @Nullable String event, Instant receivedAt, byte[] body) {}

  private final JdbcClient database;

  PaymentEvents(JdbcClient database) {
    this.database = database;
  }

  /**
   * Keeps the message, unless it is kept already: under the same event id, or as the same bytes. Of ten copies at
   * once, one writes its row, and the others wait for its commit and write nothing.
   *
   * @return the new row, or empty for a repeat
   */
  public Optional<UUID> keep(NewEvent event) {
    Instant handled = event.outcome() == null ? null : event.receivedAt();
    return database
        .sql(
            """
            INSERT INTO payment.payment_events
                   (razorpay_event_id, event, body, razorpay_payment_id, razorpay_order_id, razorpay_refund_id,
                    received_at, outcome, handled_at)
            VALUES (:id, :event, :body, :payment, :order, :refund, :received, :outcome, :handled)
            ON CONFLICT DO NOTHING
            RETURNING id
            """)
        .param("id", event.razorpayEventId(), Types.VARCHAR)
        .param("event", event.event(), Types.VARCHAR)
        .param("body", event.body())
        .param("payment", event.razorpayPaymentId(), Types.VARCHAR)
        .param("order", event.razorpayOrderId(), Types.VARCHAR)
        .param("refund", event.razorpayRefundId(), Types.VARCHAR)
        .param("received", Timestamp.from(event.receivedAt()))
        .param("outcome", event.outcome() == null ? null : event.outcome().name(), Types.VARCHAR)
        .param("handled", handled == null ? null : Timestamp.from(handled), Types.TIMESTAMP)
        .query(UUID.class)
        .optional();
  }

  public KeptEvent byId(UUID id) {
    return database
        .sql(
            """
            SELECT id, razorpay_event_id, event, razorpay_payment_id, razorpay_order_id, razorpay_refund_id,
                   received_at, outcome
              FROM payment.payment_events
             WHERE id = :id
            """)
        .param("id", id)
        .query(PaymentEvents::kept)
        .single();
  }

  /** What became of it, once. False when an earlier run wrote it first. */
  public boolean handled(UUID id, Outcome outcome, Instant now) {
    return database
            .sql(
                """
                UPDATE payment.payment_events SET outcome = :outcome, handled_at = :now
                 WHERE id = :id AND outcome IS NULL
                """)
            .param("id", id)
            .param("outcome", outcome.name())
            .param("now", Timestamp.from(now))
            .update()
        == 1;
  }

  /**
   * Deletes the messages older than this many days, by the database's own clock, which its rule {@code
   * payment_events_forget_late} reads too.
   *
   * @return how many
   */
  public int forgetOlderThan(int days) {
    return database
        .sql("DELETE FROM payment.payment_events WHERE received_at < now() - make_interval(days => :days)")
        .param("days", days)
        .update();
  }

  /**
   * Every message about a payment of these orders, the oldest first. A message belongs to an order through the
   * Razorpay order of one of its attempts, so one that is not the shop's belongs to nobody.
   */
  public List<EventOfAttempt> ofOrders(List<UUID> orders) {
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(
            """
            SELECT p.order_id, p.attempt, e.event, e.received_at, e.body
              FROM payment.payment_events e
              JOIN payment.payments p ON p.razorpay_order_id = e.razorpay_order_id
             WHERE p.order_id IN (:orders)
             ORDER BY e.received_at, e.id
            """)
        .param("orders", orders)
        .query(
            (row, number) ->
                new EventOfAttempt(
                    row.getObject("order_id", UUID.class),
                    row.getInt("attempt"),
                    row.getString("event"),
                    row.getTimestamp("received_at").toInstant(),
                    row.getBytes("body")))
        .list();
  }

  private static KeptEvent kept(ResultSet row, int number) throws SQLException {
    String outcome = row.getString("outcome");
    return new KeptEvent(
        row.getObject("id", UUID.class),
        row.getString("razorpay_event_id"),
        row.getString("event"),
        row.getString("razorpay_payment_id"),
        row.getString("razorpay_order_id"),
        row.getString("razorpay_refund_id"),
        row.getTimestamp("received_at").toInstant(),
        outcome == null ? null : Outcome.valueOf(outcome));
  }
}
