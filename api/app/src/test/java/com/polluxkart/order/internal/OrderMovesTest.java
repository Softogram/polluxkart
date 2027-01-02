package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.OrderStatus.CANCELLED;
import static com.polluxkart.order.internal.OrderStatus.CONFIRMED;
import static com.polluxkart.order.internal.OrderStatus.DELIVERED;
import static com.polluxkart.order.internal.OrderStatus.PACKED;
import static com.polluxkart.order.internal.OrderStatus.PENDING_PAYMENT;
import static com.polluxkart.order.internal.OrderStatus.RETURN_REQUESTED;
import static com.polluxkart.order.internal.OrderStatus.SHIPPED;
import static com.polluxkart.order.internal.OrderWalk.oneMore;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderPacked;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.OrderWalk.Trail;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One move at a time, through {@link OrderStates#move}, as every action will call it: what it writes, what it
 * publishes, and what it refuses without changing anything. No address of the API makes a move yet. The ids are those
 * of the test plan.
 */
@IntegrationTest
@Import(SeenOrderEvents.class)
class OrderMovesTest {

  private static final UserId ADMIN = new UserId(UUID.randomUUID());
  private static final UserId ANOTHER_ADMIN = new UserId(UUID.randomUUID());

  @Autowired private OrderStates states;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private ApplicationEventPublisher events;

  private OrderWalk walk;

  @BeforeEach
  void walker() {
    walk = new OrderWalk(database, transactions, states);
  }

  /** M1: every pair of statuses and every mover, each from an order at the pair's first status. */
  @Test
  void everyMoveOfEveryMoverIsMadeExactlyWhereTheTableAllowsIt() {
    int made = 0;
    for (OrderStatus from : OrderStatus.values()) {
      Placed waiting = walk.at(from, ADMIN);
      Trail before = walk.trailOf(waiting);
      for (OrderStatus to : OrderStatus.values()) {
        for (Mover.Kind kind : Mover.Kind.values()) {
          if (Transitions.allowed(from, to, kind).isEmpty()) {
            refused(() -> states.move(move(waiting, from, to, kind, "Checked by M1.")), OrderErrorCode.ILLEGAL_TRANSITION);
            continue;
          }
          Placed order = walk.at(from, ADMIN);
          Trail start = walk.trailOf(order);
          // Since #152 a move to RTO carries what came back of each line, since #151 a return asked for its reason,
          // since #401 an accepted return what came back and, in cash, the cash owed, and since #403 a replacement what
          // came back and the replacement, in its transaction.
          Move asked = move(order, from, to, kind, "Checked by M1.");
          TransactionTemplate transaction = new TransactionTemplate(transactions);
          Moved moved =
              to == OrderStatus.RTO
                  ? SentBackRows.sendBack(states, database, transaction, asked)
                  : to == RETURN_REQUESTED
                      ? ReturnRequestRows.ask(states, database, transaction, asked)
                      : to == OrderStatus.RETURNED
                          ? ReturnedRows.accept(states, database, transaction, asked)
                          : to == OrderStatus.REPLACEMENT_DUE
                              ? ReplacedRows.replace(states, database, transaction, asked)
                              : states.move(asked);

          assertThat(moved.from()).isEqualTo(from);
          assertThat(moved.to()).isEqualTo(to);
          Trail after = walk.trailOf(order);
          assertThat(after.status()).as("%s to %s by %s", from, to, kind).isEqualTo(to.name());
          assertThat(after.version()).isEqualTo(start.version() + 1);
          assertThat(after.history()).hasSize(start.history().size() + 1).endsWith(from + " " + to + " " + kind);
          assertThat(after.events()).hasSize(start.events().size() + 1);
          assertThat(after.auditEntries()).isEqualTo(start.auditEntries() + 1);
          made++;
        }
      }
      assertThat(walk.trailOf(waiting)).as("refused moves from %s changed nothing", from).isEqualTo(before);
    }
    // 14 since a late payment brings a cancelled order back (#144), 15 since a return is accepted with a replacement
    // (#403), 17 since the replacement is shipped and delivered (#435).
    assertThat(made).isEqualTo(17);
  }

  /** M2: everything that one move writes and publishes. */
  @Test
  void aMoveWritesItsHistoryRowItsEventAndItsAuditEntry() {
    Placed order = walk.placed(true);
    Trail before = walk.trailOf(order);
    UUID key = UUID.randomUUID();

    Moved moved =
        states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), " Packed in two boxes. ", key));

    assertThat(walk.trailOf(order)).isEqualTo(oneMore(before, "PACKED", "CONFIRMED PACKED ADMIN", "OrderPacked"));
    Map<String, Object> row =
        database.queryForMap(
            "SELECT order_id, from_status, to_status, actor, actor_id, note, move_key, at"
                + " FROM orders.order_status_history WHERE id = ?",
            moved.id());
    assertThat(row)
        .containsEntry("order_id", order.id().value())
        .containsEntry("from_status", "CONFIRMED")
        .containsEntry("to_status", "PACKED")
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", ADMIN.value())
        .containsEntry("note", "Packed in two boxes.")
        .containsEntry("move_key", key);
    assertThat(((Timestamp) row.get("at")).toInstant()).isEqualTo(moved.at());
    assertThat(moved.at()).isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> SeenOrderEvents.SEEN.contains(new OrderPacked(order.id(), order.number(), order.shopper(), moved.at())));
    Map<String, Object> entry = auditEntry(moved.id());
    assertThat(entry)
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", ADMIN.value())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number())
        .containsEntry("changes", "[{\"after\": \"PACKED\", \"field\": \"ORDER_STATUS\", \"before\": \"CONFIRMED\"}]");
    assertThat(((Timestamp) entry.get("happened_at")).toInstant()).isEqualTo(moved.at());
    assertThat(database.queryForObject("SELECT row_to_json(a)::text FROM audit.audit_log a WHERE id = ?", String.class, moved.id()))
        .as("the note is no part of the audit log")
        .doesNotContain("boxes");
  }

  /** M3: the shopper and the shop cancel, without a note. */
  @Test
  void theShopperAndTheShopCancelWithoutANote() {
    Placed confirmed = walk.placed(true);
    Placed waiting = walk.placed(false);

    Moved byShopper =
        states.move(new Move(confirmed.id(), CONFIRMED, CANCELLED, Mover.shopper(confirmed.shopper()), null, key()));
    Moved byShop = states.move(new Move(waiting.id(), PENDING_PAYMENT, CANCELLED, Mover.shop(), null, key()));

    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                SeenOrderEvents.SEEN.containsAll(
                    List.of(
                        new OrderCancelled(
                            confirmed.id(),
                            confirmed.number(),
                            confirmed.shopper(),
                            byShopper.at(),
                            "CONFIRMED",
                            byShopper.id(),
                            "SHOPPER"),
                        new OrderCancelled(
                            waiting.id(),
                            waiting.number(),
                            waiting.shopper(),
                            byShop.at(),
                            "PENDING_PAYMENT",
                            byShop.id(),
                            "SYSTEM"))));
    assertThat(auditEntry(byShopper.id()))
        .containsEntry("actor", "CUSTOMER")
        .containsEntry("actor_id", confirmed.shopper().value());
    assertThat(auditEntry(byShop.id())).containsEntry("actor", "SHOP").containsEntry("actor_id", null);
    assertThat(walk.trailOf(waiting).history()).containsExactly("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SYSTEM");
  }

  /**
   * M4: an admin who cancels, or declines a return, says why; and one who cancels also picks the reason that the
   * shopper is told (#153).
   */
  @Test
  void anAdminWhoCancelsOrDeclinesAReturnSaysWhy() {
    for (OrderStatus from : List.of(CONFIRMED, PACKED, RETURN_REQUESTED)) {
      OrderStatus to = from == RETURN_REQUESTED ? DELIVERED : CANCELLED;
      CancelReason reason = to == CANCELLED ? CancelReason.SHOPPER_ASKED : null;
      Placed order = walk.at(from, ADMIN);
      Trail before = walk.trailOf(order);

      for (String none : new String[] {null, "", "  \n\t "}) {
        refused(
            () -> states.move(new Move(order.id(), from, to, Mover.admin(ADMIN), none, reason, key())),
            OrderErrorCode.MOVE_NOTE_NEEDED);
      }
      if (to == CANCELLED) {
        refused(
            () -> states.move(new Move(order.id(), from, to, Mover.admin(ADMIN), "The shopper asked.", key())),
            OrderErrorCode.CANCEL_REASON_NEEDED);
      }
      assertThat(walk.trailOf(order)).as("%s to %s", from, to).isEqualTo(before);

      Moved moved =
          states.move(new Move(order.id(), from, to, Mover.admin(ADMIN), "The shopper asked.", reason, key()));
      assertThat(noteOf(moved)).isEqualTo("The shopper asked.");
      assertThat(database.queryForObject(
              "SELECT reason FROM orders.order_status_history WHERE id = ?", String.class, moved.id()))
          .isEqualTo(reason == null ? null : reason.name());
    }
  }

  /** M5: the same move again, with its key, is made once and answered alike. */
  @Test
  void aRepeatAnswersWithTheFirstMoveAndChangesNothing() {
    Placed order = walk.placed(true);
    UUID key = key();
    Move packing = new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key);
    Moved first = states.move(packing);
    Trail packed = walk.trailOf(order);

    assertThat(states.move(packing)).isEqualTo(first);
    assertThat(states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), "  ", key)))
        .as("a note of spaces is no note")
        .isEqualTo(first);
    assertThat(walk.trailOf(order)).isEqualTo(packed);

    ShipRequestRows.ship(states, database, order.id(), ADMIN);
    Trail shipped = walk.trailOf(order);
    assertThat(states.move(packing)).as("a late click, after the order moved on").isEqualTo(first);
    assertThat(walk.trailOf(order)).isEqualTo(shipped);
    assertThat(shipped.events()).containsExactly("OrderPacked", "OrderShipped");
    assertThat(shipped.auditEntries()).isEqualTo(2);
  }

  /** M6: the same key with anything else is a mistake, and changes nothing. */
  @Test
  void aKeyThatCameWithAnotherMoveIsRefused() {
    Placed order = walk.placed(true);
    UUID key = key();
    CancelReason stock = CancelReason.OUT_OF_STOCK;
    states.move(new Move(order.id(), CONFIRMED, CANCELLED, Mover.admin(ADMIN), "Out of stock.", stock, key));
    Trail cancelled = walk.trailOf(order);

    for (Move other :
        List.of(
            new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key),
            new Move(order.id(), CONFIRMED, CANCELLED, Mover.shopper(order.shopper()), "Out of stock.", key),
            new Move(order.id(), CONFIRMED, CANCELLED, Mover.admin(ANOTHER_ADMIN), "Out of stock.", stock, key),
            new Move(order.id(), CONFIRMED, CANCELLED, Mover.admin(ADMIN), "The courier lost it.", stock, key),
            new Move(order.id(), CONFIRMED, CANCELLED, Mover.admin(ADMIN), "Out of stock.", CancelReason.OTHER, key),
            new Move(order.id(), PACKED, CANCELLED, Mover.admin(ADMIN), "Out of stock.", stock, key))) {
      refused(() -> states.move(other), OrderErrorCode.MOVE_KEY_REUSED);
    }
    assertThat(walk.trailOf(order)).isEqualTo(cancelled);
  }

  /** M7: a key belongs to one order. */
  @Test
  void theSameKeyOnAnotherOrderIsAMoveOfThatOrder() {
    Placed one = walk.placed(true);
    Placed other = walk.placed(true);
    UUID key = key();

    Moved first = states.move(new Move(one.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key));
    Moved second = states.move(new Move(other.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key));

    assertThat(second.id()).isNotEqualTo(first.id());
    assertThat(walk.trailOf(other).status()).isEqualTo("PACKED");
  }

  /** M8: a move from a status that the order left, also inside a transaction of an action. */
  @Test
  void aMoveFromAStatusThatTheOrderLeftIsRefusedAndLeavesTheActionsTransactionAlive() {
    Placed order = walk.at(PACKED, ADMIN);
    Trail packed = walk.trailOf(order);

    refused(
        () -> states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key())),
        OrderErrorCode.ORDER_STATUS_CHANGED);
    refused(
        () -> states.move(new Move(order.id(), CONFIRMED, CANCELLED, Mover.shopper(order.shopper()), null, key())),
        OrderErrorCode.ORDER_STATUS_CHANGED);
    assertThat(walk.trailOf(order)).isEqualTo(packed);

    var refusal = new AtomicReference<ServiceException>();
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            transaction -> {
              try {
                states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key()));
              } catch (ServiceException refused) {
                refusal.set(refused);
              }
              assertThat(transaction.isRollbackOnly()).as("the action may carry on").isFalse();
              database.update("UPDATE orders.orders SET payment_status = payment_status WHERE id = ?", order.id().value());
            });
    assertThat(refusal.get().errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CHANGED);
    assertThat(walk.trailOf(order)).isEqualTo(packed);
  }

  /** M9: an order that does not exist, and another shopper's, answer alike. */
  @Test
  void noOrderAndAnotherShoppersOrderAreNotFound() {
    Placed theirs = walk.placed(true);
    Trail before = walk.trailOf(theirs);
    UserId stranger = new UserId(UUID.randomUUID());

    refused(
        () ->
            states.move(
                new Move(new OrderId(UUID.randomUUID()), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key())),
        OrderErrorCode.ORDER_NOT_FOUND);
    refused(
        () -> states.move(new Move(theirs.id(), CONFIRMED, CANCELLED, Mover.shopper(stranger), null, key())),
        OrderErrorCode.ORDER_NOT_FOUND);
    assertThat(walk.trailOf(theirs)).isEqualTo(before);
  }

  /** M10: a move whose transaction fails after it leaves nothing. */
  @Test
  void aMoveThatIsRolledBackLeavesNothing() {
    Placed order = walk.placed(true);
    Trail before = walk.trailOf(order);

    assertThatThrownBy(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        transaction -> {
                          states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key()));
                          assertThat(walk.trailOf(order).status()).isEqualTo("PACKED");
                          throw new IllegalStateException("the action failed after the move");
                        }))
        .hasMessage("the action failed after the move");

    assertThat(walk.trailOf(order)).isEqualTo(before);
  }

  /** M11: audit writes an entry once, however often it comes. */
  @Test
  void anAuditEntryThatComesTwiceIsWrittenOnce() {
    Placed order = walk.placed(true);
    Moved moved = states.move(new Move(order.id(), CONFIRMED, PACKED, Mover.admin(ADMIN), null, key()));
    Map<String, Object> first = auditEntry(moved.id());

    new TransactionTemplate(transactions)
        .executeWithoutResult(
            transaction ->
                events.publishEvent(
                    new AuditEntry(
                        moved.id(),
                        moved.at(),
                        Actor.admin(ADMIN),
                        AuditedAction.ORDER_STATUS_CHANGED,
                        order.number(),
                        List.of(new AuditEntry.Change(AuditedField.ORDER_STATUS, "CONFIRMED", "PACKED")),
                        null)));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE listener_id = 'audit.write' AND status NOT IN ('COMPLETED', 'FAILED')
                       AND serialized_event LIKE ?
                    """,
                    Boolean.class,
                    // Only this entry's, because another test may have left one of its own unfinished.
                    "%" + moved.id() + "%"));

    assertThat(database.queryForObject("SELECT count(*) FROM audit.audit_log WHERE id = ?", Integer.class, moved.id()))
        .isEqualTo(1);
    assertThat(auditEntry(moved.id())).isEqualTo(first);
  }

  /** M12: a parcel that arrives is delivered once; a declined return is not a second delivery. */
  @Test
  void aDeclinedReturnIsNoSecondDelivery() {
    Placed order = walk.at(SHIPPED, ADMIN);
    states.move(Move.delivery(order.id(), SHIPPED, DELIVERED, Mover.admin(ADMIN), Delivering.today(), key()));
    ReturnRequestRows.ask(
        states,
        database,
        new TransactionTemplate(transactions),
        new Move(order.id(), DELIVERED, RETURN_REQUESTED, Mover.admin(ADMIN), null, key()));
    states.move(new Move(order.id(), RETURN_REQUESTED, DELIVERED, Mover.admin(ADMIN), "It was not broken.", key()));

    assertThat(walk.trailOf(order).events())
        .containsExactly(
            "OrderPacked", "OrderShipped", "OrderDelivered", "OrderReturnRequested", "OrderReturnDeclined");
  }

  /**
   * H8 of docs/design/test/issue-149-pack-and-ship.md: a packed order moves to SHIPPED only with the key of its ship
   * request. Another key, or a move with no request at all, is refused here before the database refuses it too.
   */
  @Test
  void aShipWithAnotherKeyThanItsRequestIsRefused() {
    Placed waiting = walk.at(PACKED, ADMIN);
    Placed asked = walk.at(PACKED, ADMIN);
    ShipRequestRows.write(database, asked.id(), ADMIN);
    Trail before = walk.trailOf(asked);

    for (Placed order : List.of(waiting, asked)) {
      assertThatThrownBy(() -> states.move(new Move(order.id(), PACKED, SHIPPED, Mover.admin(ADMIN), null, key())))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("only with the key of its ship request");
    }
    assertThat(walk.trailOf(asked)).isEqualTo(before);
    assertThat(walk.trailOf(waiting).events()).containsExactly("OrderPacked");
  }

  // Helpers.

  private Move move(Placed order, OrderStatus from, OrderStatus to, Mover.Kind kind, String note) {
    Mover mover =
        switch (kind) {
          case SHOPPER -> Mover.shopper(order.shopper());
          case ADMIN -> Mover.admin(ADMIN);
          case SYSTEM -> Mover.shop();
        };
    // An admin's cancel gives a reason too (#153), and no other move has one.
    CancelReason reason = Transitions.needsReason(to, kind) ? CancelReason.OTHER : null;
    // A packed order is shipped only as its ship request asked, with the request's key (#149), and a replacement only
    // as its replacement ship request asked (#435).
    boolean allowed = Transitions.allowed(from, to, kind).isPresent();
    UUID key =
        allowed && to == SHIPPED
            ? ShipRequestRows.write(database, order.id(), ADMIN)
            : allowed && to == OrderStatus.REPLACEMENT_SHIPPED
                ? ReplacementShipRequestRows.write(database, order.id(), ADMIN)
                : key();
    // A delivery gives its day, today in India (#455).
    LocalDate on = Transitions.delivers(from, to) ? Delivering.today() : null;
    return new Move(order.id(), from, to, mover, note, reason, on, key);
  }

  private static UUID key() {
    return UUID.randomUUID();
  }

  private static void refused(ThrowingCallable move, OrderErrorCode code) {
    assertThatThrownBy(move)
        .isInstanceOfSatisfying(ServiceException.class, refusal -> assertThat(refusal.errorCode()).isEqualTo(code));
  }

  private String noteOf(Moved moved) {
    return database.queryForObject("SELECT note FROM orders.order_status_history WHERE id = ?", String.class, moved.id());
  }

  /** The audit entry of a move, once audit's listener wrote it. */
  private Map<String, Object> auditEntry(UUID id) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> database.queryForObject("SELECT count(*) FROM audit.audit_log WHERE id = ?", Integer.class, id) == 1);
    return database.queryForMap(
        "SELECT happened_at, actor, actor_id, action, subject, changes::text AS changes, request_id"
            + " FROM audit.audit_log WHERE id = ?",
        id);
  }
}
