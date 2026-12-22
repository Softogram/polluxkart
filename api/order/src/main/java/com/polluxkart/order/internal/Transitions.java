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
import static com.polluxkart.order.internal.OrderStatus.RETURN_REQUESTED;
import static com.polluxkart.order.internal.OrderStatus.RTO;
import static com.polluxkart.order.internal.OrderStatus.SHIPPED;

import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderPacked;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.api.OrderShipped;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The transition table: every move of an order's status that the shop allows, who may make it, whether they must say
 * why, and what it announces (docs/design/low-level/issue-146-order-state-machine.md). Every other move is refused.
 * The database keeps a copy in orders.status_moves, and a test keeps the two the same.
 */
public final class Transitions {

  /** What a move announces, an event of {@code order.api}. */
  @FunctionalInterface
  public interface Announcement {
    Object of(OrderId order, String number, UserId shopper, Instant at);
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
          new Rule(PENDING_PAYMENT, CONFIRMED, by(SYSTEM), NO_NOTE, OrderConfirmed::new),
          new Rule(PENDING_PAYMENT, CANCELLED, by(SYSTEM, SHOPPER), NO_NOTE, cancelled(PENDING_PAYMENT)),
          new Rule(CONFIRMED, PACKED, by(ADMIN), NO_NOTE, OrderPacked::new),
          new Rule(CONFIRMED, CANCELLED, by(SHOPPER, ADMIN), by(ADMIN), cancelled(CONFIRMED)),
          new Rule(PACKED, SHIPPED, by(ADMIN), NO_NOTE, OrderShipped::new),
          new Rule(PACKED, CANCELLED, by(ADMIN), by(ADMIN), cancelled(PACKED)),
          new Rule(SHIPPED, DELIVERED, by(ADMIN), NO_NOTE, OrderDelivered::new),
          new Rule(SHIPPED, RTO, by(ADMIN), NO_NOTE, OrderSentBack::new),
          new Rule(DELIVERED, RETURN_REQUESTED, by(SHOPPER), NO_NOTE, OrderReturnRequested::new),
          new Rule(RETURN_REQUESTED, RETURNED, by(ADMIN), NO_NOTE, OrderReturned::new),
          new Rule(RETURN_REQUESTED, DELIVERED, by(ADMIN), by(ADMIN), OrderReturnDeclined::new));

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

  private static Set<Mover.Kind> by(Mover.Kind first, Mover.Kind... others) {
    return EnumSet.of(first, others);
  }

  /** {@link OrderCancelled} names the status that the order left. */
  private static Announcement cancelled(OrderStatus left) {
    return (order, number, shopper, at) -> new OrderCancelled(order, number, shopper, at, left.name());
  }
}
