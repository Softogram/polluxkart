package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One move of an order that somebody asks for: from the status that they saw to the next one.
 *
 * @param from the status that the mover saw, such as the one on the admin's screen. The move is refused when the order
 *     is no longer at it
 * @param note a few words of why, kept in the order's history. Spaces at its ends are dropped, and a note of spaces is
 *     none
 * @param reason why an admin cancelled, which the shopper is told (#153). Exactly for an admin's cancel, and null for
 *     every other move
 * @param deliveredOn the day of India on which the courier delivered the parcel, as the admin gave it (#455). Exactly
 *     for a move that delivers one ({@link Transitions#delivers}), and null for every other move
 * @param key the idempotency key: the same move sent again with it is made once. The page makes one for each press;
 *     the shop makes one from what caused the move, such as the id of a payment's event
 */
public record Move(
    OrderId order,
    OrderStatus from,
    OrderStatus to,
    Mover by,
    @Nullable String note,
    @Nullable CancelReason reason,
    @Nullable LocalDate deliveredOn,
    UUID key) {

  /** The longest note, in characters. The database refuses a longer one too. */
  public static final int LONGEST_NOTE = 500;

  public Move {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(by, "by");
    Objects.requireNonNull(key, "key");
    note = note == null || note.isBlank() ? null : note.strip();
    if (note != null && note.codePointCount(0, note.length()) > LONGEST_NOTE) {
      throw new IllegalArgumentException("a note has at most " + LONGEST_NOTE + " characters");
    }
    if (reason != null && !Transitions.needsReason(to, by.kind())) {
      throw new IllegalArgumentException("only an admin's cancel gives a reason, not a move to " + to + " by " + by.kind());
    }
    if ((deliveredOn != null) != Transitions.delivers(from, to)) {
      throw new IllegalArgumentException("a delivery gives its day, and no other move does: " + from + " to " + to);
    }
  }

  /** A move that delivers no parcel: every move but a delivery. */
  public Move(
      OrderId order,
      OrderStatus from,
      OrderStatus to,
      Mover by,
      @Nullable String note,
      @Nullable CancelReason reason,
      UUID key) {
    this(order, from, to, by, note, reason, null, key);
  }

  /** A move that gives no reason and delivers no parcel: every move but an admin's cancel and a delivery. */
  public Move(OrderId order, OrderStatus from, OrderStatus to, Mover by, @Nullable String note, UUID key) {
    this(order, from, to, by, note, null, null, key);
  }

  /**
   * A delivery of the sale's parcel or of the replacement's (#455), on the day that the mover gives.
   *
   * @param on the day of India on which the courier delivered it
   */
  public static Move delivery(OrderId order, OrderStatus from, OrderStatus to, Mover by, LocalDate on, UUID key) {
    return new Move(order, from, to, by, null, null, Objects.requireNonNull(on, "on"), key);
  }
}
