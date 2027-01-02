package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Mover.Kind.ADMIN;
import static com.polluxkart.order.internal.Mover.Kind.SHOPPER;
import static com.polluxkart.order.internal.Mover.Kind.SYSTEM;
import static com.polluxkart.order.internal.OrderStatus.CANCELLED;
import static com.polluxkart.order.internal.OrderStatus.CONFIRMED;
import static com.polluxkart.order.internal.OrderStatus.DELIVERED;
import static com.polluxkart.order.internal.OrderStatus.PACKED;
import static com.polluxkart.order.internal.OrderStatus.PENDING_PAYMENT;
import static com.polluxkart.order.internal.OrderStatus.RETURNED;
import static com.polluxkart.order.internal.OrderStatus.REPLACEMENT_DUE;
import static com.polluxkart.order.internal.OrderStatus.REPLACEMENT_SHIPPED;
import static com.polluxkart.order.internal.OrderStatus.REPLACED;
import static com.polluxkart.order.internal.OrderStatus.RETURN_REQUESTED;
import static com.polluxkart.order.internal.OrderStatus.RTO;
import static com.polluxkart.order.internal.OrderStatus.SHIPPED;

import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderPacked;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.api.OrderReplacementShipped;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.api.OrderShipped;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The transition table: every move of an order's status that the shop allows, who may make it, whether they must say
 * why, and what it announces (docs/design/low-level/issue-146-order-state-machine.md). Every other move is refused.
 * The database keeps a copy in orders.status_moves, and a test keeps the two the same.
 */
public final class Transitions {

  /**
   * What a move announces, an event of {@code order.api}.
   *
   * @param move the id of the move's row in the order's history
   * @param by who made it
   * @param deliveredOn the day of India on which the courier delivered the order or its replacement, as the admin gave
   *     it (#455): exactly for a move that {@link #delivers}, and null for every other
   */
  @FunctionalInterface
  public interface Announcement {
    Object of(
        UUID move,
        Mover.Kind by,
        OrderId order,
        String number,
        UserId shopper,
        Instant at,
        @Nullable LocalDate deliveredOn);
  }

  /** An event that names the order and the time, and neither the move nor its mover. */
  @FunctionalInterface
  private interface OfTheOrder {
    Object of(OrderId order, String number, UserId shopper, Instant at);
  }

  /** An event of a delivery, which names the day on which the courier delivered it besides the moment (#455). */
  @FunctionalInterface
  private interface OfTheDelivery {
    Object of(OrderId order, String number, UserId shopper, Instant at, LocalDate deliveredOn);
  }

  /**
   * An event that names the move too, because one order can take it more than once, and what follows each move is
   * keyed by it: a return asked for, declined and asked for again gets an email each time (#151).
   */
  @FunctionalInterface
  private interface OfTheMove {
    Object of(OrderId order, String number, UserId shopper, Instant at, UUID move);
  }

  /**
   * One move.
   *
   * @param by who may make it
   * @param mustSayWhy those of them who must write a note, because the shopper is told the reason
   */
  public record Rule(
      OrderStatus from, OrderStatus to, Set<Mover.Kind> by, Set<Mover.Kind> mustSayWhy, Announcement announce) {

    public Rule {
      Objects.requireNonNull(from, "from");
      Objects.requireNonNull(to, "to");
      Objects.requireNonNull(announce, "announce");
      by = Set.copyOf(by);
      mustSayWhy = Set.copyOf(mustSayWhy);
      if (from == to) {
        throw new IllegalArgumentException("a move changes the status: " + from);
      }
      if (by.isEmpty() || !by.containsAll(mustSayWhy)) {
        throw new IllegalArgumentException("who must say why may make the move: " + from + " to " + to);
      }
    }

    public boolean allows(Mover.Kind mover) {
      return by.contains(mover);
    }

    public boolean needsNote(Mover.Kind mover) {
      return mustSayWhy.contains(mover);
    }
  }

  private static final Set<Mover.Kind> NO_NOTE = Set.of();

  /** The table, in the order of the lifecycle document. */
  public static final List<Rule> TABLE =
      List.of(
          new Rule(PENDING_PAYMENT, CONFIRMED, by(SYSTEM), NO_NOTE, ofTheOrder(OrderConfirmed::new)),
          new Rule(PENDING_PAYMENT, CANCELLED, by(SYSTEM, SHOPPER), NO_NOTE, cancelled(PENDING_PAYMENT)),
          // A late payment brings back an order that the shop cancelled when its time to pay ran out (#144).
          new Rule(CANCELLED, CONFIRMED, by(SYSTEM), NO_NOTE, ofTheOrder(OrderConfirmed::new)),
          new Rule(CONFIRMED, PACKED, by(ADMIN), NO_NOTE, ofTheOrder(OrderPacked::new)),
          new Rule(CONFIRMED, CANCELLED, by(SHOPPER, ADMIN), by(ADMIN), cancelled(CONFIRMED)),
          new Rule(PACKED, SHIPPED, by(ADMIN), NO_NOTE, ofTheOrder(OrderShipped::new)),
          new Rule(PACKED, CANCELLED, by(ADMIN), by(ADMIN), cancelled(PACKED)),
          new Rule(SHIPPED, DELIVERED, by(ADMIN), NO_NOTE, ofTheDelivery(OrderDelivered::new)),
          new Rule(SHIPPED, RTO, by(ADMIN), NO_NOTE, ofTheOrder(OrderSentBack::new)),
          // At launch the shopper asks the shop, and an admin records the request (#151); E20-05 adds the shopper.
          new Rule(DELIVERED, RETURN_REQUESTED, by(ADMIN), NO_NOTE, ofTheMove(OrderReturnRequested::new)),
          new Rule(RETURN_REQUESTED, RETURNED, by(ADMIN), NO_NOTE, ofTheOrder(OrderReturned::new)),
          new Rule(RETURN_REQUESTED, REPLACEMENT_DUE, by(ADMIN), NO_NOTE, ofTheOrder(OrderReplacementDue::new)),
          // #435: the replacement leaves with its challan, and is delivered.
          new Rule(
              REPLACEMENT_DUE, REPLACEMENT_SHIPPED, by(ADMIN), NO_NOTE, ofTheOrder(OrderReplacementShipped::new)),
          new Rule(REPLACEMENT_SHIPPED, REPLACED, by(ADMIN), NO_NOTE, ofTheDelivery(OrderReplaced::new)),
          new Rule(RETURN_REQUESTED, DELIVERED, by(ADMIN), by(ADMIN), ofTheMove(OrderReturnDeclined::new)));

  private record Pair(OrderStatus from, OrderStatus to) {}

  /** Building it refuses a pair that stands twice. */
  private static final Map<Pair, Rule> BY_PAIR =
      TABLE.stream().collect(Collectors.toUnmodifiableMap(rule -> new Pair(rule.from(), rule.to()), Function.identity()));

  private Transitions() {}

  /** The row of a pair of statuses, or nothing when no move leads from one to the other. */
  public static Optional<Rule> between(OrderStatus from, OrderStatus to) {
    return Optional.ofNullable(BY_PAIR.get(new Pair(from, to)));
  }

  /** The row of a move that this mover may make, or nothing when the table refuses it. */
  public static Optional<Rule> allowed(OrderStatus from, OrderStatus to, Mover.Kind mover) {
    return between(from, to).filter(rule -> rule.allows(mover));
  }

  /**
   * Whether this move gives a reason that the shopper is told, besides its note: an admin's cancel does (#153), and no
   * other move. The database says the same ({@code order_status_history_reason_of_an_admins_cancel}).
   */
  public static boolean needsReason(OrderStatus to, Mover.Kind mover) {
    return to == CANCELLED && mover == ADMIN;
  }

  /**
   * Whether this move delivers a parcel to its shopper, the sale's or the replacement's (#455), and so gives the day on
   * which the courier delivered it: SHIPPED to DELIVERED, and REPLACEMENT_SHIPPED to REPLACED. A declined return moves
   * to DELIVERED too, and delivers nothing. The database says the same ({@code
   * order_status_history_delivered_on_of_a_delivery}).
   */
  public static boolean delivers(OrderStatus from, OrderStatus to) {
    return (from == SHIPPED && to == DELIVERED) || (from == REPLACEMENT_SHIPPED && to == REPLACED);
  }

  private static Set<Mover.Kind> by(Mover.Kind first, Mover.Kind... others) {
    return EnumSet.of(first, others);
  }

  private static Announcement ofTheOrder(OfTheOrder event) {
    return (move, by, order, number, shopper, at, deliveredOn) -> event.of(order, number, shopper, at);
  }

  private static Announcement ofTheDelivery(OfTheDelivery event) {
    return (move, by, order, number, shopper, at, deliveredOn) ->
        event.of(order, number, shopper, at, Objects.requireNonNull(deliveredOn, "deliveredOn"));
  }

  private static Announcement ofTheMove(OfTheMove event) {
    return (move, by, order, number, shopper, at, deliveredOn) -> event.of(order, number, shopper, at, move);
  }

  /**
   * {@link OrderCancelled} names the status that the order left, the move and who made it, so that what follows a
   * cancel knows whose it was and makes its keys from the move (#137).
   */
  private static Announcement cancelled(OrderStatus left) {
    return (move, by, order, number, shopper, at, deliveredOn) ->
        new OrderCancelled(order, number, shopper, at, left.name(), move, by.name());
  }
}
