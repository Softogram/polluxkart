package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for the status of an order, whatever the program does. Each statement is sent as
 * {@code pk_app}, the login of the running shop, straight to the database, and breaks one rule only. Orders here are
 * walked by rows of their history written by hand, not by {@link OrderStates}. The ids are those of the test plan.
 */
@IntegrationTest
class OrderMoveRulesTest {

  private static final String A_NOTE = "Checked by a rule.";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private OrderWalk walk;

  @BeforeEach
  void walker() {
    walk = new OrderWalk(database, transactions, states);
  }

  /** D1: the shop changes no status itself. */
  @Test
  void theShopMayNotChangeAStatusOrAVersionItself() {
    Placed order = walk.placed(true);
    Object id = order.id().value();

    for (String statement :
        List.of(
            "UPDATE orders.orders SET status = 'PACKED' WHERE id = ?",
            "UPDATE orders.orders SET version = version + 1 WHERE id = ?",
            "UPDATE orders.orders SET status = 'PACKED', version = version + 1 WHERE id = ?")) {
      assertThatThrownBy(() -> database.update(statement, id)).as(statement).hasMessageContaining("permission denied");
    }
    // Written here to the status that the order has: since #150 a cash order's cash becomes collected only with its
    // record (orders_cash_collected_as_recorded, CashCollectionTablesTest), and this asks only for the right.
    assertThat(database.update("UPDATE orders.orders SET payment_status = 'COD_PENDING' WHERE id = ?", id))
        .as("the payments of E13 and the cash of #150 change it")
        .isEqualTo(1);
    String locked =
        new TransactionTemplate(transactions)
            .execute(
                transaction ->
                    database.queryForObject("SELECT status FROM orders.orders WHERE id = ? FOR UPDATE", String.class, id));
    assertThat(locked).as("the shop may lock the row of an order").isEqualTo("CONFIRMED");
  }

  /** D2: every move that orders.status_moves does not hold is refused, and each that it holds is applied. */
  @Test
  void onlyTheMovesOfTheTableAreApplied() {
    Placed waiting = walk.placed(false);
    int applied = 0;
    for (OrderStatus from : OrderStatus.values()) {
      for (OrderStatus to : OrderStatus.values()) {
        for (Mover.Kind actor : Mover.Kind.values()) {
          if (Transitions.allowed(from, to, actor).isEmpty()) {
            assertThat(refusal(waiting, from, to, actor, A_NOTE, UUID.randomUUID()))
                .as("%s to %s by %s", from, to, actor)
                .contains("order_status_history_move_allowed");
            continue;
          }
          Placed order = walkedByHand(from);
          assertThat(refusal(order, from, to, actor, A_NOTE, keyFor(order, to))).isEmpty();
          assertThat(statusAndVersion(order)).isEqualTo(to + " " + (OrderWalk.wayTo(from).size() + 1));
          applied++;
        }
      }
    }
    // 14 since a late payment brings a cancelled order back (#144), 15 since a return is accepted with a replacement
    // (#403), 17 since the replacement is shipped and delivered (#435).
    assertThat(applied).isEqualTo(17);
    assertThat(statusAndVersion(waiting)).isEqualTo("PENDING_PAYMENT 0");
    assertThat(walk.trailOf(waiting).history()).hasSize(1);
  }

  /** D3: a move from a status that the order does not have. */
  @Test
  void aMoveFromAnotherStatusThanTheOrdersIsRefused() {
    Placed waiting = walk.placed(false);

    assertThat(refusal(waiting, OrderStatus.CONFIRMED, OrderStatus.PACKED, Mover.Kind.ADMIN, null, UUID.randomUUID()))
        .contains("order_status_history_from_holds");
    assertThat(statusAndVersion(waiting)).isEqualTo("PENDING_PAYMENT 0");
  }

  /** D4: the notes. */
  @Test
  void aMoveThatNeedsANoteHasOneOfAtMostFiveHundredCharacters() {
    Placed order = walk.placed(true);
    OrderStatus from = OrderStatus.CONFIRMED;
    OrderStatus to = OrderStatus.CANCELLED;

    assertThat(refusal(order, from, to, Mover.Kind.ADMIN, null, UUID.randomUUID()))
        .contains("order_status_history_note_given");
    assertThat(refusal(order, from, to, Mover.Kind.ADMIN, "", UUID.randomUUID()))
        .contains("order_status_history_note_form");
    assertThat(refusal(order, from, to, Mover.Kind.ADMIN, "न".repeat(501), UUID.randomUUID()))
        .contains("order_status_history_note_form");
    assertThat(statusAndVersion(order)).isEqualTo("CONFIRMED 0");
    assertThat(refusal(order, from, to, Mover.Kind.ADMIN, "न".repeat(500), UUID.randomUUID())).isEmpty();
    assertThat(refusal(walk.placed(true), from, to, Mover.Kind.SHOPPER, null, UUID.randomUUID()))
        .as("the shopper may cancel without a note")
        .isEmpty();
  }

  /** D5: the keys. */
  @Test
  void everyMoveHasAKeyThatMovesItsOrderOnce() {
    Placed waiting = walk.placed(false);

    assertThat(refusal(waiting, OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED, Mover.Kind.SYSTEM, null, null))
        .contains("order_status_history_key_given");
    assertThat(firstRow(waiting, "PENDING_PAYMENT", "SHOPPER", UUID.randomUUID()))
        .as("a first row has no key")
        .contains("order_status_history_key_given");
    UUID key = UUID.randomUUID();
    assertThat(refusal(waiting, OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.Kind.SYSTEM, null, key))
        .isEmpty();
    assertThat(refusal(waiting, OrderStatus.CONFIRMED, OrderStatus.PACKED, Mover.Kind.ADMIN, null, key))
        .contains("order_status_history_key_once");
    assertThat(statusAndVersion(waiting)).isEqualTo("CONFIRMED 1");
    assertThat(refusal(walk.placed(false), OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.Kind.SYSTEM, null, key))
        .as("the same key on another order")
        .isEmpty();
  }

  /** D6: the first row of an order. */
  @Test
  void anOrderStartsOnceWithItsOwnStatusByItsShopper() {
    Placed waiting = walk.placed(false);

    assertThat(firstRow(waiting, "PENDING_PAYMENT", "SHOPPER", null)).contains("order_status_history_starts_once");
    assertThat(firstRow(waiting, "CONFIRMED", "SHOPPER", null))
        .contains("order_status_history_starts_with_the_order");
    assertThat(firstRow(waiting, "PENDING_PAYMENT", "ADMIN", null)).contains("order_status_history_first_move");
    assertThat(firstRow(waiting, "PENDING_PAYMENT", "SYSTEM", null)).contains("order_status_history_first_move");
    assertThat(refusal(waiting, OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.Kind.SYSTEM, null, UUID.randomUUID()))
        .isEmpty();
    assertThat(firstRow(waiting, "CONFIRMED", "SHOPPER", null))
        .as("after a move")
        .contains("order_status_history_starts_with_the_order");
    assertThat(walk.trailOf(waiting).history())
        .containsExactly("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM");
  }

  /** D7: the database's copy of the table is the table, and the shop cannot change it. */
  @Test
  void theDatabaseHoldsTheSameTableAndTheShopCannotChangeIt() {
    Set<String> expected = new HashSet<>();
    for (Transitions.Rule rule : Transitions.TABLE) {
      for (Mover.Kind actor : rule.by()) {
        expected.add(rule.from() + " " + rule.to() + " " + actor + " " + rule.needsNote(actor));
      }
    }

    assertThat(
            database.queryForList(
                "SELECT from_status || ' ' || to_status || ' ' || actor || ' ' || note_required FROM orders.status_moves",
                String.class))
        .containsExactlyInAnyOrderElementsOf(expected);
    for (String statement :
        List.of(
            "INSERT INTO orders.status_moves VALUES ('SHIPPED', 'CANCELLED', 'ADMIN', true)",
            "UPDATE orders.status_moves SET note_required = false",
            "DELETE FROM orders.status_moves")) {
      assertThatThrownBy(() -> database.update(statement)).as(statement).hasMessageContaining("permission denied");
    }
  }

  /** D8: the statuses and movers that the database knows are those of the code. */
  @Test
  void theDatabaseKnowsTheStatusesAndMoversOfTheCode() {
    List<String> statuses = Arrays.stream(OrderStatus.values()).map(Enum::name).toList();
    List<String> movers = Arrays.stream(Mover.Kind.values()).map(Enum::name).toList();

    for (String check : List.of("orders_status_known", "status_moves_from_known", "status_moves_to_known")) {
      assertThat(namesIn(check)).as(check).containsExactlyInAnyOrderElementsOf(statuses);
    }
    for (String check : List.of("status_moves_actor_known", "order_status_history_actor_known")) {
      assertThat(namesIn(check)).as(check).containsExactlyInAnyOrderElementsOf(movers);
    }
    assertThat(namesIn("order_status_history_reason_known"))
        .as("the reasons of an admin's cancel (#153)")
        .containsExactlyInAnyOrderElementsOf(Arrays.stream(CancelReason.values()).map(Enum::name).toList());
  }

  /** T1 of #153: a reason that the shop does not know. */
  @Test
  void aReasonIsOneOfTheList() {
    Placed order = walk.placed(true);

    assertThat(
            refusal(
                order,
                OrderStatus.CONFIRMED,
                OrderStatus.CANCELLED,
                Mover.Kind.ADMIN,
                A_NOTE,
                "LOST_IN_THE_POST",
                UUID.randomUUID()))
        .contains("order_status_history_reason_known");
    assertThat(statusAndVersion(order)).isEqualTo("CONFIRMED 0");
    for (CancelReason reason : CancelReason.values()) {
      Placed another = walk.placed(true);
      assertThat(
              refusal(
                  another,
                  OrderStatus.CONFIRMED,
                  OrderStatus.CANCELLED,
                  Mover.Kind.ADMIN,
                  A_NOTE,
                  reason.name(),
                  UUID.randomUUID()))
          .as("%s", reason)
          .isEmpty();
    }
  }

  /** T2 of #153: a reason exactly with an admin's cancel, and with no other move. */
  @Test
  void onlyAnAdminsCancelHasAReason() {
    Placed order = walk.placed(true);
    OrderStatus from = OrderStatus.CONFIRMED;
    OrderStatus to = OrderStatus.CANCELLED;
    String reason = CancelReason.SHOPPER_ASKED.name();

    assertThat(refusal(order, from, to, Mover.Kind.ADMIN, A_NOTE, null, UUID.randomUUID()))
        .as("an admin's cancel without a reason")
        .contains("order_status_history_reason_of_an_admins_cancel");
    assertThat(refusal(order, from, to, Mover.Kind.SHOPPER, null, reason, UUID.randomUUID()))
        .as("a shopper's cancel with one")
        .contains("order_status_history_reason_of_an_admins_cancel");
    assertThat(refusal(order, from, OrderStatus.PACKED, Mover.Kind.ADMIN, null, reason, UUID.randomUUID()))
        .as("an admin's pack with one")
        .contains("order_status_history_reason_of_an_admins_cancel");
    Placed waiting = walk.placed(false);
    assertThat(
            refusal(waiting, OrderStatus.PENDING_PAYMENT, to, Mover.Kind.SYSTEM, null, reason, UUID.randomUUID()))
        .as("the shop's own cancel with one")
        .contains("order_status_history_reason_of_an_admins_cancel");
    assertThat(statusAndVersion(order)).isEqualTo("CONFIRMED 0");
    assertThat(statusAndVersion(waiting)).isEqualTo("PENDING_PAYMENT 0");
  }

  /** D9: a new order starts as an order is placed, with the first row of its history. */
  @Test
  void anOrderStartsAsItIsPlacedWithItsFirstRow() {
    for (Map<String, Object> start :
        List.of(
            Map.<String, Object>of("status", "SHIPPED", "payment_status", "COD_PENDING"),
            Map.<String, Object>of("status", "CONFIRMED", "payment_status", "COD_COLLECTED"),
            Map.<String, Object>of("status", "CONFIRMED", "payment_status", "COD_PENDING", "version", 3))) {
      assertThat(savedOrder(start, true)).as("%s", start).contains("orders_start_placed");
    }
    assertThat(savedOrder(Map.of("status", "CONFIRMED", "payment_status", "COD_PENDING"), false))
        .contains("orders_start_in_history");
    assertThat(savedOrder(Map.of("status", "CONFIRMED", "payment_status", "COD_PENDING"), true)).isEmpty();
  }

  /** H4 of #149: a ship request is written only for a packed order, once, and its key only once. */
  @Test
  void aShipRequestIsOnlyForAPackedOrderAndOnlyOnce() {
    Placed confirmed = walkedByHand(OrderStatus.CONFIRMED);
    Placed packed = walkedByHand(OrderStatus.PACKED);
    Placed other = walkedByHand(OrderStatus.PACKED);
    UserId admin = new UserId(UUID.randomUUID());

    assertThat(refusal(() -> ShipRequestRows.write(database, confirmed.id(), admin)))
        .contains("ship_requests_of_packed_orders");
    UUID key = ShipRequestRows.write(database, packed.id(), admin);
    assertThat(refusal(() -> ShipRequestRows.write(database, packed.id(), admin))).contains("ship_requests_order_once");
    assertThat(
            refusal(
                () ->
                    database.update(
                        """
                        INSERT INTO orders.ship_requests
                            (order_id, request_key, courier_id, tracking_number, asked_by, asked_at)
                        VALUES (?, ?, ?, 'AWB1', ?, now())
                        """,
                        other.id().value(),
                        key,
                        ShipRequestRows.NO_COURIER,
                        admin.value())))
        .contains("ship_requests_key_once");
    for (String statement :
        List.of(
            "UPDATE orders.ship_requests SET tracking_number = 'AWB2' WHERE order_id = ?",
            "DELETE FROM orders.ship_requests WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, packed.id().value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
  }

  /**
   * H5 of #149: a packed order moves to SHIPPED only with the key of its ship request, and once shipping began it
   * moves nowhere else.
   */
  @Test
  void aPackedOrderIsShippedOnlyAsItsRequestAsked() {
    Placed order = walkedByHand(OrderStatus.PACKED);

    assertThat(refusal(order, OrderStatus.PACKED, OrderStatus.SHIPPED, Mover.Kind.ADMIN, null, UUID.randomUUID()))
        .as("without a request")
        .contains("order_status_history_shipped_as_asked");
    UUID key = ShipRequestRows.write(database, order.id(), new UserId(UUID.randomUUID()));
    assertThat(refusal(order, OrderStatus.PACKED, OrderStatus.SHIPPED, Mover.Kind.ADMIN, null, UUID.randomUUID()))
        .as("with another key")
        .contains("order_status_history_shipped_as_asked");
    assertThat(refusal(order, OrderStatus.PACKED, OrderStatus.CANCELLED, Mover.Kind.ADMIN, A_NOTE, UUID.randomUUID()))
        .contains("order_status_history_shipping_began");
    assertThat(statusAndVersion(order)).isEqualTo("PACKED 1");

    assertThat(refusal(order, OrderStatus.PACKED, OrderStatus.SHIPPED, Mover.Kind.ADMIN, null, key)).isEmpty();
    assertThat(statusAndVersion(order)).isEqualTo("SHIPPED 2");
  }

  // Helpers.

  /** An order at this status, walked there by rows of its history written by hand, along the shortest way. */
  private Placed walkedByHand(OrderStatus status) {
    List<Transitions.Rule> way = OrderWalk.wayTo(status);
    OrderStatus start = way.isEmpty() ? status : way.get(0).from();
    Placed order = walk.placed(start == OrderStatus.CONFIRMED);
    for (Transitions.Rule step : way) {
      Mover.Kind actor = step.by().stream().sorted().findFirst().orElseThrow();
      assertThat(refusal(order, step.from(), step.to(), actor, A_NOTE, keyFor(order, step.to()))).isEmpty();
    }
    return order;
  }

  /**
   * A new key for a move, for a move to SHIPPED the key of a ship request written for it (#149), and for a move to
   * REPLACEMENT_SHIPPED the key of a replacement ship request (#435).
   */
  private UUID keyFor(Placed order, OrderStatus to) {
    return switch (to) {
      case SHIPPED -> ShipRequestRows.write(database, order.id(), new UserId(UUID.randomUUID()));
      case REPLACEMENT_SHIPPED -> ReplacementShipRequestRows.write(database, order.id(), new UserId(UUID.randomUUID()));
      default -> UUID.randomUUID();
    };
  }

  /**
   * Adds a move to the order's history by hand, with a reason exactly for an admin's cancel (#153). Returns what the
   * database said when it refused, or nothing.
   */
  private String refusal(
      Placed order, OrderStatus from, OrderStatus to, Mover.Kind actor, @Nullable String note, @Nullable UUID key) {
    String reason = Transitions.needsReason(to, actor) ? CancelReason.OTHER.name() : null;
    return refusal(order, from, to, actor, note, reason, key);
  }

  /** The same, with this reason. */
  private String refusal(
      Placed order,
      OrderStatus from,
      OrderStatus to,
      Mover.Kind actor,
      @Nullable String note,
      @Nullable String reason,
      @Nullable UUID key) {
    UUID actorId =
        switch (actor) {
          case SHOPPER -> order.shopper().value();
          case ADMIN -> UUID.randomUUID();
          case SYSTEM -> null;
        };
    // Since #152 a move to RTO carries what came back of each line, since #151 a return asked for its reason, and
    // since #401 an accepted return what came back and, in cash, the cash owed, and since #403 a replacement what came
    // back and the replacement, with the cash collected before the move, which the database checks when it ends.
    return refusal(
        () -> {
          if (from == OrderStatus.RETURN_REQUESTED && to == OrderStatus.REPLACEMENT_DUE) {
            ReturnedRows.collect(database, order.id(), UUID.randomUUID());
          }
          // Since #455 a delivery carries its day, today in India.
          Instant now = Instant.now();
          database.update(
              """
              INSERT INTO orders.order_status_history
                  (order_id, from_status, to_status, actor, actor_id, note, reason, move_key, at, delivered_on)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
              """,
              order.id().value(),
              from.name(),
              to.name(),
              actor.name(),
              actorId,
              note,
              reason,
              key,
              Timestamp.from(now),
              Transitions.delivers(from, to) ? DeliveryDays.dayOf(now) : null);
          if (to == OrderStatus.RTO) {
            SentBackRows.write(database, order.id());
          }
          if (to == OrderStatus.RETURN_REQUESTED) {
            ReturnRequestRows.write(database, order.id());
          }
          if (to == OrderStatus.RETURNED) {
            ReturnedRows.collect(database, order.id(), UUID.randomUUID());
            ReturnedRows.write(database, order.id());
          }
          if (to == OrderStatus.REPLACEMENT_DUE) {
            ReplacedRows.write(database, order.id());
          }
        });
  }

  /** Adds a first row to the order's history by hand: one with no status before it. */
  private String firstRow(Placed order, String status, String actor, @Nullable UUID key) {
    return refusal(
        () ->
            database.update(
                """
                INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, move_key, at)
                VALUES (?, NULL, ?, ?, ?, ?, now())
                """,
                order.id().value(),
                status,
                actor,
                actor.equals("SYSTEM") ? null : UUID.randomUUID(),
                key));
  }

  /**
   * Writes a confirmed order of cash on delivery with these columns changed, its line, and its first row when asked,
   * in one transaction. Returns what the database said when it refused, or nothing.
   */
  private String savedOrder(Map<String, Object> changes, boolean withFirstRow) {
    UUID id = UUID.randomUUID();
    Object status = changes.get("status");
    Object paymentStatus = changes.get("payment_status");
    Object version = changes.getOrDefault("version", 0);
    return refusal(
        () -> {
          database.update(
              """
              INSERT INTO orders.orders (
                  id, number, user_id, status, payment_status, version, payment_method, reservation_id, units,
                  goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
                  delivery_sgst_paise, delivery_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise,
                  igst_paise, supply, place_of_supply, shop_state, deliver_to, phone, line1, city, state, pincode,
                  district, fewest_days, most_days, placed_at)
              VALUES (?, 'PK2612-' || lpad(nextval('orders.order_numbers')::text, 5, '0'), gen_random_uuid(), ?, ?, ?,
                      'CASH_ON_DELIVERY', gen_random_uuid(), 1, 2999900, 0, 0, 0, 0, 0, 0, 2999900, 2542288, 228806,
                      228806, 0, 'WITHIN_STATE', 'UTTAR_PRADESH', 'UTTAR_PRADESH', 'Priya Sharma', '9876543210',
                      'Flat 4B, Lotus Apartments', 'Lucknow', 'UTTAR_PRADESH', '226001', 'Lucknow', 2, 4, now())
              """,
              id,
              status,
              paymentStatus,
              version);
          database.update(
              """
              INSERT INTO orders.order_items (
                  order_id, position, sku_id, slug, name, brand, choices, hsn_code, gst_rate_bps, mrp_paise,
                  unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
                  igst_paise)
              VALUES (?, 1, gen_random_uuid(), 'galaxy-a56', 'Galaxy A56', 'Samsung', 'Black', '8517', 1800,
                      3499900, 2999900, 1, 2999900, 0, 2542288, 228806, 228806, 0)
              """,
              id);
          if (withFirstRow) {
            database.update(
                """
                INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
                VALUES (?, NULL, ?, 'SHOPPER', gen_random_uuid(), now())
                """,
                id,
                status);
          }
        });
  }

  /** Runs the statements in one transaction. Returns what the database said when it refused, or nothing. */
  private String refusal(Runnable statements) {
    try {
      new TransactionTemplate(transactions).executeWithoutResult(transaction -> statements.run());
      return "";
    } catch (RuntimeException refused) {
      var messages = new StringBuilder();
      for (Throwable cause = refused; cause != null; cause = cause.getCause()) {
        messages.append(cause.getMessage()).append('\n');
      }
      return messages.toString();
    }
  }

  private String statusAndVersion(Placed order) {
    return database.queryForObject(
        "SELECT status || ' ' || version FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  /** The quoted names that a check of the database allows, such as 'PACKED'. */
  private List<String> namesIn(String check) {
    String definition =
        database.queryForObject(
            "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?", String.class, check);
    var names = new ArrayList<String>();
    Matcher quoted = Pattern.compile("'([A-Z_]+)'").matcher(definition);
    while (quoted.find()) {
      names.add(quoted.group(1));
    }
    return names;
  }
}
