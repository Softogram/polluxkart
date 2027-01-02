package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.order.internal.persistence.StatusHistory.Held;
import com.polluxkart.order.internal.persistence.StatusHistory.Written;
import com.polluxkart.shared.ServiceException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one way to change the status of an order: along the transition table ({@link Transitions}), from the status that
 * the mover saw, once for each key, with a row of the order's history, the move's event and an audit entry in one
 * transaction. Every action (paying, packing, shipping, delivering, cancelling, returning) calls {@link #move} and
 * writes no status itself. The design: docs/design/low-level/issue-146-order-state-machine.md.
 */
@Service
public class OrderStates {

  private final StatusHistory history;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  OrderStates(
      StatusHistory history, ApplicationEventPublisher events, Clock clock, PlatformTransactionManager transactions) {
    this.history = history;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Moves the order, or answers with the move that its key made before. It joins a transaction that is open already,
   * so that an action can make another change of the order service together with the move; it calls no other service.
   * A refusal leaves that transaction able to commit.
   *
   * @throws ServiceException {@code illegal_transition}, {@code move_note_needed}, {@code order_not_found}, {@code
   *     move_key_reused}, {@code order_status_changed}, {@code order_being_shipped} for a move of a packed order
   *     whose shipping began (#149) but to SHIPPED, and for a delivery {@code delivered_before_shipping} or {@code
   *     delivered_in_the_future} when its day is not one of its {@link DeliveryDays} (#455). Nothing changed then
   */
  public Moved move(Move asked) {
    Mover.Kind mover = asked.by().kind();
    Transitions.Rule rule =
        Transitions.allowed(asked.from(), asked.to(), mover)
            .orElseThrow(
                () ->
                    new ServiceException(
                        OrderErrorCode.ILLEGAL_TRANSITION,
                        "no move from " + asked.from() + " to " + asked.to() + " by " + mover));
    if (rule.needsNote(mover) && asked.note() == null) {
      throw new ServiceException(
          OrderErrorCode.MOVE_NOTE_NEEDED, "a move from " + asked.from() + " to " + asked.to() + " says why");
    }
    if (Transitions.needsReason(asked.to(), mover) && asked.reason() == null) {
      throw new ServiceException(OrderErrorCode.CANCEL_REASON_NEEDED, "an admin's cancel gives a reason");
    }
    // A refusal leaves the transaction, so that it does not doom a transaction of the action that is open around it:
    // the action may catch it and carry on. Nothing was written before a refusal.
    Outcome outcome = Objects.requireNonNull(transaction.execute(status -> moveHeld(asked, rule)));
    if (outcome.refusal() != null) {
      throw outcome.refusal();
    }
    return Objects.requireNonNull(outcome.moved());
  }

  /** What happened under the lock: the move, or why it was refused. */
  private record Outcome(@Nullable Moved moved, @Nullable ServiceException refusal) {

    static Outcome made(Moved moved) {
      return new Outcome(moved, null);
    }

    static Outcome refused(OrderErrorCode code, String why) {
      return new Outcome(null, new ServiceException(code, why));
    }
  }

  private Outcome moveHeld(Move asked, Transitions.Rule rule) {
    // Held until the transaction ends: a move of another request waits here, and then reads what this one did.
    Optional<Held> found = history.hold(asked.order()).filter(held -> mayMove(asked.by(), held));
    if (found.isEmpty()) {
      return Outcome.refused(OrderErrorCode.ORDER_NOT_FOUND, "no order " + asked.order().value());
    }
    Held order = found.get();
    Optional<Written> earlier = history.moveWith(asked.order(), asked.key());
    if (earlier.isPresent()) {
      return repeated(earlier.get(), asked);
    }
    if (order.status() != asked.from()) {
      return Outcome.refused(
          OrderErrorCode.ORDER_STATUS_CHANGED,
          "the order is " + order.status() + ", not " + asked.from() + " as the mover saw");
    }
    if (asked.from() == OrderStatus.PACKED) {
      // Once an admin began shipping it, the order moves only to SHIPPED, with the ship request's key (#149). The
      // database refuses any other move too (orders.move_follows_ship_request).
      Optional<UUID> shipping = history.shippingKey(asked.order());
      if (shipping.isPresent() && asked.to() != OrderStatus.SHIPPED) {
        return Outcome.refused(OrderErrorCode.ORDER_BEING_SHIPPED, "an admin began shipping the order");
      }
      if (asked.to() == OrderStatus.SHIPPED && !shipping.equals(Optional.of(asked.key()))) {
        throw new IllegalStateException("an order is shipped only with the key of its ship request");
      }
    }
    // The replacement moves to REPLACEMENT_SHIPPED only with the key of its request (#435), as the database says too
    // (orders.move_follows_replacement_ship_request). REPLACEMENT_DUE leads nowhere else.
    if (asked.to() == OrderStatus.REPLACEMENT_SHIPPED
        && !history.replacementShippingKey(asked.order()).equals(Optional.of(asked.key()))) {
      throw new IllegalStateException("a replacement is shipped only with the key of its request");
    }
    // As the database keeps it, so that a repeat answers with the same moment.
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    LocalDate deliveredOn = asked.deliveredOn();
    if (deliveredOn != null) {
      // The day is checked against the moment that the move writes, as the database checks it
      // (order_status_history_delivered_on_not_after_the_move, _not_before_shipping). The order is held, so the move
      // that brought it to its status is the newest one there, and never changes.
      Instant left =
          history
              .enteredAt(asked.order(), asked.from())
              .orElseThrow(() -> new IllegalStateException("order " + asked.order().value() + " never left"));
      DeliveryDays days = DeliveryDays.of(left, at);
      Optional<OrderErrorCode> refusal = days.refusalOf(deliveredOn);
      if (refusal.isPresent()) {
        return Outcome.refused(
            refusal.get(),
            "a parcel that left on " + days.earliest() + " is delivered from then to today, " + days.latest()
                + " in India, not on " + deliveredOn);
      }
    }
    UUID id = history.write(asked, at);
    events.publishEvent(
        rule.announce().of(id, asked.by().kind(), asked.order(), order.number(), order.shopper(), at, deliveredOn));
    List<AuditEntry.Change> changes = new ArrayList<>();
    changes.add(new AuditEntry.Change(AuditedField.ORDER_STATUS, asked.from().name(), asked.to().name()));
    if (deliveredOn != null) {
      changes.add(new AuditEntry.Change(AuditedField.ORDER_DELIVERED_ON, null, deliveredOn.toString()));
    }
    events.publishEvent(
        new AuditEntry(
            id, at, asked.by().actor(), AuditedAction.ORDER_STATUS_CHANGED, order.number(), changes, MDC.get("requestId")));
    return Outcome.made(new Moved(id, asked.from(), asked.to(), at, deliveredOn));
  }

  /** A shopper moves only their own orders; an admin and the shop move any. */
  private static boolean mayMove(Mover mover, Held order) {
    return mover.kind() != Mover.Kind.SHOPPER || order.shopper().equals(mover.user());
  }

  /** The earlier move of the key, when it is this move again. */
  private static Outcome repeated(Written earlier, Move asked) {
    boolean same =
        earlier.from() == asked.from()
            && earlier.to() == asked.to()
            && earlier.by().equals(asked.by())
            && Objects.equals(earlier.note(), asked.note())
            && earlier.reason() == asked.reason()
            && Objects.equals(earlier.deliveredOn(), asked.deliveredOn());
    if (!same) {
      return Outcome.refused(
          OrderErrorCode.MOVE_KEY_REUSED, "the key moved the order from " + earlier.from() + " to " + earlier.to());
    }
    return Outcome.made(new Moved(earlier.id(), earlier.from(), earlier.to(), earlier.at(), earlier.deliveredOn()));
  }
}
