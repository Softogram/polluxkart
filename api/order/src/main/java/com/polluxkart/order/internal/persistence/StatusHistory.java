package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.CancelReason;
import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The status of an order and the moves of its history. The database applies a new row of the history to its order
 * (orders.apply_status_move), so this is the only code that changes a status, and only OrderStates calls it.
 */
@Repository
public class StatusHistory {

  private final JdbcClient database;

  StatusHistory(JdbcClient database) {
    this.database = database;
  }

  /** An order as a move needs it. */
  public record Held(OrderStatus status, String number, UserId shopper) {}

  /**
   * A move as its history keeps it.
   *
   * @param deliveredOn the day on which the courier delivered the parcel, as the mover gave it, for a delivery (#455)
   */
  public record Written(
      UUID id,
      OrderStatus from,
      OrderStatus to,
      Mover by,
      @Nullable String note,
      @Nullable CancelReason reason,
      Instant at,
      @Nullable LocalDate deliveredOn) {}

  /**
   * The order, with its row locked until the transaction ends, so that a move from another request waits for this
   * one and then reads what it did. Call it in a transaction. Nothing when no order has this id.
   */
  public Optional<Held> hold(OrderId order) {
    return database
        .sql("SELECT status, number, user_id FROM orders.orders WHERE id = :order FOR UPDATE")
        .param("order", order.value())
        .query(
            (row, number) ->
                new Held(
                    OrderStatus.valueOf(row.getString("status")),
                    row.getString("number"),
                    new UserId(row.getObject("user_id", UUID.class))))
        .optional();
  }

  /**
   * The key of the order's ship request, once an admin began shipping it (#149), or nothing. Ask it after {@link
   * #hold}, in a statement of its own, so that it reads a request that was saved while this waited for the lock.
   */
  public Optional<UUID> shippingKey(OrderId order) {
    return database
        .sql("SELECT request_key FROM orders.ship_requests WHERE order_id = :order")
        .param("order", order.value())
        .query(UUID.class)
        .optional();
  }

  /**
   * The key of the order's replacement ship request, once an admin began shipping its replacement (#435), or nothing.
   * Ask it after {@link #hold}, as {@link #shippingKey}.
   */
  public Optional<UUID> replacementShippingKey(OrderId order) {
    return database
        .sql("SELECT request_key FROM orders.replacement_ship_requests WHERE order_id = :order")
        .param("order", order.value())
        .query(UUID.class)
        .optional();
  }

  /**
   * When an admin marked the order delivered from SHIPPED (#150): the moment of the press, which its parcel keeps as the
   * moment that the shop learnt of the delivery, or nothing. The day on which the courier delivered it is the move's
   * own (#455).
   */
  public Optional<Instant> deliveredAt(OrderId order) {
    return database
        .sql(
            """
            SELECT at FROM orders.order_status_history
             WHERE order_id = :order AND from_status = 'SHIPPED' AND to_status = 'DELIVERED'
             ORDER BY at, id LIMIT 1
            """)
        .param("order", order.value())
        .query((row, number) -> row.getTimestamp("at").toInstant())
        .optional();
  }

  /**
   * When the order last moved to this status, such as SHIPPED: the moment that its parcel left, for a delivery from
   * there (#455). Nothing when it never did. Ask it after {@link #hold}, as {@link #shippingKey}.
   */
  public Optional<Instant> enteredAt(OrderId order, OrderStatus status) {
    return database
        .sql(
            """
            SELECT at FROM orders.order_status_history
             WHERE order_id = :order AND to_status = :status
             ORDER BY at DESC, id DESC LIMIT 1
            """)
        .param("order", order.value())
        .param("status", status.name())
        .query((row, number) -> row.getTimestamp("at").toInstant())
        .optional();
  }

  /** The move of this order that came with this key, or nothing. */
  public Optional<Written> moveWith(OrderId order, UUID key) {
    return database
        .sql(
            """
            SELECT id, from_status, to_status, actor, actor_id, note, reason, at, delivered_on
              FROM orders.order_status_history
             WHERE order_id = :order AND move_key = :key
            """)
        .param("order", order.value())
        .param("key", key)
        .query(
            (row, number) -> {
              UUID actor = row.getObject("actor_id", UUID.class);
              String reason = row.getString("reason");
              return new Written(
                  row.getObject("id", UUID.class),
                  OrderStatus.valueOf(row.getString("from_status")),
                  OrderStatus.valueOf(row.getString("to_status")),
                  new Mover(Mover.Kind.valueOf(row.getString("actor")), actor == null ? null : new UserId(actor)),
                  row.getString("note"),
                  reason == null ? null : CancelReason.valueOf(reason),
                  row.getTimestamp("at").toInstant(),
                  row.getObject("delivered_on", LocalDate.class));
            })
        .optional();
  }

  /**
   * Adds the move to the order's history, and the database changes the order's status with it, from {@code
   * move.from()} only. Call it in a transaction, with the order held.
   *
   * @return the id of the new row
   */
  public UUID write(Move move, Instant at) {
    UserId actor = move.by().user();
    CancelReason reason = move.reason();
    return database
        .sql(
            """
            INSERT INTO orders.order_status_history
                (order_id, from_status, to_status, actor, actor_id, note, reason, move_key, at, delivered_on)
            VALUES (:order, :from, :to, :actor, :actorId, :note, :reason, :key, :at, :deliveredOn)
            RETURNING id
            """)
        .param("order", move.order().value())
        .param("from", move.from().name())
        .param("to", move.to().name())
        .param("actor", move.by().kind().name())
        .param("actorId", actor == null ? null : actor.value())
        .param("note", move.note())
        .param("reason", reason == null ? null : reason.name())
        .param("key", move.key())
        .param("at", Timestamp.from(at))
        // A day of the calendar, which no zone of the server moves (pgjdbc writes a LocalDate as a date as it is).
        .param("deliveredOn", move.deliveredOn(), Types.DATE)
        .query(UUID.class)
        .single();
  }
}
