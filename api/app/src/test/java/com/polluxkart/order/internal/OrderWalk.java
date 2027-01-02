package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orders for the tests of moves. Each is placed as the order service saves one (#133), as {@code pk_app} in one
 * transaction: one phone at Rs 29,999 inside Uttar Pradesh, with the first row of its history. Placing it through
 * checkout is #133's own tests', and would need stock and a cart for every order. Then it walks along the table to the
 * status that a test needs, with {@link OrderStates#move} itself, but for an admin's cancel, a delivery, a parcel that
 * came back, a return asked for and a return accepted, which it writes quietly.
 */
final class OrderWalk {

  /** The note of each move of a walk, which every move may have. */
  static final String NOTE = "Walked here by a test.";

  /** An order that is saved. */
  record Placed(OrderId id, String number, UserId shopper) {}

  private final JdbcTemplate database;
  private final TransactionTemplate transaction;
  private final OrderStates states;

  OrderWalk(JdbcTemplate database, PlatformTransactionManager transactions, OrderStates states) {
    this.database = database;
    this.transaction = new TransactionTemplate(transactions);
    this.states = states;
  }

  /** An order waiting for its payment online, or confirmed for cash on delivery, with the first row of its history. */
  Placed placed(boolean cash) {
    return placed(cash, new UserId(UUID.randomUUID()));
  }

  /** The same, of this shopper, who may have other orders. */
  Placed placed(boolean cash, UserId of) {
    return placedWhile(cash, of, () -> {});
  }

  /**
   * The same, with work done after the order's rows are written and before they are committed. An order paid in cash
   * holds its shopper's lock of {@code orders.cash_shoppers} for that long.
   */
  Placed placedWhile(boolean cash, UserId of, Runnable beforeTheCommit) {
    return placed(cash, of, Instant.now(), UUID.randomUUID(), UUID.randomUUID(), beforeTheCommit);
  }

  /**
   * The same, of this shopper, placed at this moment with this id: for the tests of a list, where two orders of one
   * moment are kept apart by their ids alone (#136).
   */
  Placed placedAt(boolean cash, UserId of, Instant when, UUID id) {
    return placed(cash, of, when, id, UUID.randomUUID(), () -> {});
  }

  /** An order that waits for its payment online, and holds the units of this reservation of inventory's (#139). */
  Placed placedHolding(UserId of, UUID id, UUID reservation) {
    return placedHoldingAt(of, id, reservation, Instant.now());
  }

  /** The same, placed at this moment: for the tests of the time to pay that runs out (#142). */
  Placed placedHoldingAt(UserId of, UUID id, UUID reservation, Instant when) {
    return placed(false, of, when, id, reservation, null, () -> {});
  }

  /**
   * The same, whose line is of this version, the one that the reservation holds: a late payment holds the units of
   * the order's lines again (#144), and finds none of a version that does not exist.
   */
  Placed placedHoldingAt(UserId of, UUID id, UUID reservation, UUID sku, Instant when) {
    return placed(false, of, when, id, reservation, sku, () -> {});
  }

  private Placed placed(
      boolean cash, UserId of, Instant when, UUID id, UUID reservation, Runnable beforeTheCommit) {
    return placed(cash, of, when, id, reservation, null, beforeTheCommit);
  }

  private Placed placed(
      boolean cash,
      UserId of,
      Instant when,
      UUID id,
      UUID reservation,
      @Nullable UUID sku,
      Runnable beforeTheCommit) {
    UUID shopper = of.value();
    String status = cash ? "CONFIRMED" : "PENDING_PAYMENT";
    Timestamp at = Timestamp.from(when);
    String number =
        transaction.execute(
            state -> {
              String saved =
                  database.queryForObject(
                      """
                      INSERT INTO orders.orders (
                          id, number, user_id, status, payment_method, payment_status, reservation_id, units,
                          goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
                          delivery_sgst_paise, delivery_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise,
                          igst_paise, supply, place_of_supply, shop_state, deliver_to, phone, line1, city, state,
                          pincode, district, fewest_days, most_days, placed_at)
                      VALUES (?, 'PK2612-' || lpad(nextval('orders.order_numbers')::text, 5, '0'), ?, ?, ?, ?,
                              ?, 1, 2999900, 0, 0, 0, 0, 0, 0, 2999900, 2542288, 228806, 228806, 0,
                              'WITHIN_STATE', 'UTTAR_PRADESH', 'UTTAR_PRADESH', 'Priya Sharma', '9876543210',
                              'Flat 4B, Lotus Apartments', 'Lucknow', 'UTTAR_PRADESH', '226001', 'Lucknow', 2, 4, ?)
                      RETURNING number
                      """,
                      String.class,
                      id,
                      shopper,
                      status,
                      cash ? "CASH_ON_DELIVERY" : "ONLINE",
                      cash ? "COD_PENDING" : "AWAITING",
                      reservation,
                      at);
              database.update(
                  """
                  INSERT INTO orders.order_items (
                      order_id, position, sku_id, slug, name, brand, choices, hsn_code, gst_rate_bps, mrp_paise,
                      unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
                      igst_paise)
                  VALUES (?, 1, coalesce(?::uuid, gen_random_uuid()), 'galaxy-a56', 'Galaxy A56', 'Samsung', 'Black',
                          '8517', 1800, 3499900, 2999900, 1, 2999900, 0, 2542288, 228806, 228806, 0)
                  """,
                  id,
                  sku);
              database.update(
                  """
                  INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
                  VALUES (?, NULL, ?, 'SHOPPER', ?, ?)
                  """,
                  id,
                  status,
                  shopper,
                  at);
              beforeTheCommit.run();
              return saved;
            });
    return new Placed(new OrderId(id), Objects.requireNonNull(number), new UserId(shopper));
  }

  /**
   * An order as placing writes it, in one transaction as {@code pk_app}: lines of one phone at Rs 29,999 each, the
   * first with Rs 5,000 off by the coupon DIWALI10 when there is one, and a fee for cash of Rs 49 when it is paid in
   * cash, inside Uttar Pradesh, to an address with every line. So the totals differ: for the tests of lists and sums
   * (#147, #163).
   */
  Placed placedAt(UserId shopper, Instant when, int lines, boolean coupon, boolean cash) {
    return placedAt(shopper, when, lines, coupon, cash, null);
  }

  /**
   * The same, with this picture on the first line, as placing saves the version's first picture (#424): the JSON of a
   * {@code CatalogPicture}, or none.
   */
  Placed placedAt(
      UserId shopper, Instant when, int lines, boolean coupon, boolean cash, @Nullable String firstPicture) {
    UUID id = UUID.randomUUID();
    long goods = 2_999_900L * lines;
    long discount = coupon ? 500_000L : 0;
    long fee = cash ? 4_900L : 0;
    // A line of Rs 29,999 holds 25,422.88 and twice 2,288.06 of GST; less the coupon, 21,185.59, 1,906.71 and 1,906.70.
    long taxable = 2_542_288L * lines - (coupon ? 2_542_288L - 2_118_559L : 0) + (cash ? 4_153 : 0);
    long cgst = 228_806L * lines - (coupon ? 228_806L - 190_671L : 0) + (cash ? 374 : 0);
    long sgst = 228_806L * lines - (coupon ? 228_806L - 190_670L : 0) + (cash ? 373 : 0);
    String status = cash ? "CONFIRMED" : "PENDING_PAYMENT";
    String number =
        transaction
            .execute(
                state -> {
                  String saved =
                      database.queryForObject(
                          """
                          INSERT INTO orders.orders (
                              id, number, user_id, status, payment_method, payment_status, reservation_id, units,
                              goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise,
                              delivery_cgst_paise, delivery_sgst_paise, delivery_igst_paise, cash_fee_paise,
                              cash_fee_taxable_paise, cash_fee_cgst_paise, cash_fee_sgst_paise, total_paise,
                              taxable_paise, cgst_paise, sgst_paise, igst_paise, supply, place_of_supply, shop_state,
                              deliver_to, phone, line1, line2, landmark, city, state, pincode, district, fewest_days,
                              most_days, placed_at, coupon_code)
                          VALUES (?, ? || lpad(nextval('orders.order_numbers')::text, 5, '0'), ?, ?, ?, ?,
                                  gen_random_uuid(), ?, ?, ?, 0, 0, 0, 0, 0, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'WITHIN_STATE',
                                  'UTTAR_PRADESH', 'UTTAR_PRADESH', 'Priya Sharma', '9876543210',
                                  'Flat 4B, Lotus Apartments', 'Gomti Nagar', 'Near the park', 'Lucknow',
                                  'UTTAR_PRADESH', '226010', 'Lucknow', 2, 4, ?, ?)
                          RETURNING number
                          """,
                          String.class,
                          id,
                          OurShop.LETTERS + "2612-",
                          shopper.value(),
                          status,
                          cash ? "CASH_ON_DELIVERY" : "ONLINE",
                          cash ? "COD_PENDING" : "AWAITING",
                          lines,
                          goods,
                          discount,
                          fee,
                          cash ? 4_153 : 0,
                          cash ? 374 : 0,
                          cash ? 373 : 0,
                          goods - discount + fee,
                          taxable,
                          cgst,
                          sgst,
                          Timestamp.from(when),
                          coupon ? "DIWALI10" : null);
                  // The last line first, so that the database keeps them in another order than the cart.
                  for (int position = lines; position >= 1; position--) {
                    boolean off = coupon && position == 1;
                    database.update(
                        """
                        INSERT INTO orders.order_items (
                            order_id, position, sku_id, slug, name, brand, choices, picture, hsn_code, gst_rate_bps,
                            mrp_paise, unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise,
                            cgst_paise, sgst_paise, igst_paise)
                        VALUES (?, ?, gen_random_uuid(), 'galaxy-a56', ?, 'Samsung', 'Black', CAST(? AS jsonb), '8517',
                                1800, 3499900, 2999900, 1, 2999900, ?, ?, ?, ?, 0)
                        """,
                        id,
                        position,
                        "Galaxy A56 " + position,
                        position == 1 ? firstPicture : null,
                        off ? 500_000 : 0,
                        off ? 2_118_559 : 2_542_288,
                        off ? 190_671 : 228_806,
                        off ? 190_670 : 228_806);
                  }
                  database.update(
                      """
                      INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
                      VALUES (?, NULL, ?, 'SHOPPER', ?, ?)
                      """,
                      id,
                      status,
                      shopper.value(),
                      Timestamp.from(when));
                  return saved;
                });
    return new Placed(new OrderId(id), Objects.requireNonNull(number), shopper);
  }

  /**
   * An order at this status, walked there along the shortest way of the table. Each move is made by the first mover
   * that its row names, an admin with this id, and with {@link #NOTE}.
   */
  Placed at(OrderStatus status, UserId admin) {
    List<Transitions.Rule> way = wayTo(status);
    return walk(placed((way.isEmpty() ? status : way.get(0).from()) == OrderStatus.CONFIRMED), way, admin);
  }

  /**
   * An order of this shopper at this status, paid in cash or online, walked there as {@link #at} walks. An order paid
   * in cash never waits for a payment, so it cannot be at {@code PENDING_PAYMENT}.
   */
  Placed at(OrderStatus status, boolean cash, UserId shopper, UserId admin) {
    List<OrderStatus> start = List.of(cash ? OrderStatus.CONFIRMED : OrderStatus.PENDING_PAYMENT);
    return walk(placed(cash, shopper), way(status, start), admin);
  }

  /** An order that is saved, walked on to this status as {@link #at} walks. */
  Placed walked(Placed order, OrderStatus status, boolean cash, UserId admin) {
    List<OrderStatus> start = List.of(cash ? OrderStatus.CONFIRMED : OrderStatus.PENDING_PAYMENT);
    return walk(order, way(status, start), admin);
  }

  private Placed walk(Placed order, List<Transitions.Rule> way, UserId admin) {
    for (Transitions.Rule step : way) {
      // A cancel by the shop or an admin where the table allows one: a shopper's cancel starts what follows it (#137),
      // stock, refunds and an email, which these made-up orders have no use for, and which would run beside the test.
      // An admin's cancel starts the same since #153, so the walk writes it quietly (cancelQuietly).
      boolean cancel = step.to() == OrderStatus.CANCELLED;
      Mover.Kind kind =
          step.by().stream()
              .sorted(
                  Comparator.comparing((Mover.Kind each) -> cancel && each == Mover.Kind.SHOPPER)
                      .thenComparing(Comparator.naturalOrder()))
              .findFirst()
              .orElseThrow();
      if (cancel && kind == Mover.Kind.ADMIN) {
        cancelQuietly(order, step.from(), admin);
        continue;
      }
      // A delivery starts what follows it since #150, its parcel marked and an email, and these made-up orders have no
      // parcel.
      if (step.from() == OrderStatus.SHIPPED && step.to() == OrderStatus.DELIVERED) {
        deliverQuietly(order, admin);
        continue;
      }
      // An order that comes back starts what follows it since #152, its parcel, credit note, stock, refund and email,
      // and these made-up orders have none of them.
      if (step.from() == OrderStatus.SHIPPED && step.to() == OrderStatus.RTO) {
        sendBackQuietly(order, admin);
        continue;
      }
      // A return asked for starts what follows it since #151, an email, and carries its reason.
      if (step.to() == OrderStatus.RETURN_REQUESTED) {
        askReturnQuietly(order, admin);
        continue;
      }
      // An accepted return starts what follows it since #401, its credit note, stock, refund and email, and carries
      // what came back and, in cash, the cash that is owed.
      if (step.to() == OrderStatus.RETURNED) {
        acceptQuietly(order, admin);
        continue;
      }
      // A return accepted with a replacement starts what follows it since #403, its stock and email, and carries what
      // came back, its replacement and, in cash, its cash collected.
      if (step.to() == OrderStatus.REPLACEMENT_DUE) {
        replaceQuietly(order, admin);
        continue;
      }
      // A replacement that left, or was delivered, starts what follows it since #435, its parcel marked and an email,
      // and these made-up orders have no parcel and no challan.
      if (step.to() == OrderStatus.REPLACEMENT_SHIPPED || step.to() == OrderStatus.REPLACED) {
        moveQuietly(order, step.from(), step.to(), admin);
        continue;
      }
      Mover mover =
          switch (kind) {
            case SHOPPER -> Mover.shopper(order.shopper());
            case ADMIN -> Mover.admin(admin);
            case SYSTEM -> Mover.shop();
          };
      // A packed order is shipped only as its ship request asked (#149).
      UUID key =
          step.to() == OrderStatus.SHIPPED
              ? ShipRequestRows.write(database, order.id(), Objects.requireNonNull(mover.user()))
              : UUID.randomUUID();
      states.move(new Move(order.id(), step.from(), step.to(), mover, NOTE, key));
    }
    return order;
  }

  /**
   * An admin's cancel of the order, with {@link #NOTE} and the reason that says nothing, written as a row of its
   * history alone. The table's trigger moves the order, as for every move. Since #153 what follows a person's cancel
   * also follows an admin's: its stock, its refunds and an email. These made-up orders have none of them, and the
   * listeners would run beside the test, so no event is published, and no audit entry is written. A test of an admin's
   * cancel itself cancels through the shop's address ({@code AdminCancelsTest}).
   */
  void cancelQuietly(Placed order, OrderStatus from, UserId admin) {
    database.update(
        """
        INSERT INTO orders.order_status_history
            (order_id, from_status, to_status, actor, actor_id, note, reason, move_key, at)
        VALUES (?, ?, 'CANCELLED', 'ADMIN', ?, ?, 'OTHER', ?, ?)
        """,
        order.id().value(),
        from.name(),
        admin.value(),
        NOTE,
        UUID.randomUUID(),
        // The clock of the shop, as for every other move. The database's own may be some milliseconds ahead of it.
        Timestamp.from(Instant.now()));
  }

  /**
   * An admin's delivery of a shipped order, with {@link #NOTE}, written as a row of its history alone, as {@link
   * #cancelQuietly} writes a cancel: since #150 its parcel is marked delivered and its shopper gets an email, and these
   * made-up orders have no parcel. It was delivered today in India, as the database asks since #455. A test of the
   * delivery itself delivers through the shop's address ({@code DeliveredTest}).
   */
  void deliverQuietly(Placed order, UserId admin) {
    Instant now = Instant.now();
    database.update(
        """
        INSERT INTO orders.order_status_history
            (order_id, from_status, to_status, actor, actor_id, note, move_key, at, delivered_on)
        VALUES (?, 'SHIPPED', 'DELIVERED', 'ADMIN', ?, ?, ?, ?, ?)
        """,
        order.id().value(),
        admin.value(),
        NOTE,
        UUID.randomUUID(),
        Timestamp.from(now),
        DeliveryDays.dayOf(now));
  }

  /**
   * An admin's record that a shipped order came back, with {@link #NOTE} and every unit back on sale, written as a row
   * of its history and the rows of what came back, in one transaction, as the database asks since #152. No event is
   * published, as for {@link #deliverQuietly}. A test of the parcel that comes back itself uses the shop's address
   * ({@code SentBackTest}).
   */
  void sendBackQuietly(Placed order, UserId admin) {
    transaction.executeWithoutResult(
        status -> {
          database.update(
              """
              INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
              VALUES (?, 'SHIPPED', 'RTO', 'ADMIN', ?, ?, ?, ?)
              """,
              order.id().value(),
              admin.value(),
              NOTE,
              UUID.randomUUID(),
              Timestamp.from(Instant.now()));
          SentBackRows.write(database, order.id());
        });
  }

  /**
   * An admin's record that the shopper of a delivered order asked to return it, with {@link #NOTE} and the reason
   * DAMAGED, written as a row of its history and its reason, in one transaction, as the database asks since #151. No
   * event is published, as for {@link #deliverQuietly}. A test of returns itself uses the shop's address ({@code
   * ReturnsTest}).
   */
  void askReturnQuietly(Placed order, UserId admin) {
    transaction.executeWithoutResult(
        status -> {
          database.update(
              """
              INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
              VALUES (?, 'DELIVERED', 'RETURN_REQUESTED', 'ADMIN', ?, ?, ?, ?)
              """,
              order.id().value(),
              admin.value(),
              NOTE,
              UUID.randomUUID(),
              Timestamp.from(Instant.now()));
          ReturnRequestRows.write(database, order.id());
        });
  }

  /**
   * An admin's accept of the return that an order waits for, with {@link #NOTE} and every unit back on sale, written as
   * a row of its history and the rows of what came back, in one transaction, as the database asks since #401. The cash
   * of an order in cash is recorded first, and owed with the move. No event is published, as for {@link
   * #deliverQuietly}. A test of accepting a return itself uses the shop's address ({@code ReturnAcceptTest}).
   */
  void acceptQuietly(Placed order, UserId admin) {
    transaction.executeWithoutResult(
        status -> {
          ReturnedRows.collect(database, order.id(), admin.value());
          database.update(
              """
              INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
              VALUES (?, 'RETURN_REQUESTED', 'RETURNED', 'ADMIN', ?, ?, ?, ?)
              """,
              order.id().value(),
              admin.value(),
              NOTE,
              UUID.randomUUID(),
              Timestamp.from(Instant.now()));
          ReturnedRows.write(database, order.id());
        });
  }

  /**
   * An admin's accept of the return that an order waits for with a replacement, with every unit back on sale and a
   * made-up reservation for its units, written as a row of its history and the rows of what came back and of the
   * replacement, in one transaction, as the database asks since #403. The cash of an order in cash is recorded first.
   * No event is published, as for {@link #acceptQuietly}. A test of a replacement itself uses the shop's address
   * ({@code ReplacementTest}).
   */
  void replaceQuietly(Placed order, UserId admin) {
    transaction.executeWithoutResult(
        status -> {
          ReturnedRows.collect(database, order.id(), admin.value());
          database.update(
              """
              INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
              VALUES (?, 'RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', ?, ?, ?, ?)
              """,
              order.id().value(),
              admin.value(),
              NOTE,
              UUID.randomUUID(),
              Timestamp.from(Instant.now()));
          ReplacedRows.write(database, order.id());
        });
  }

  /**
   * An admin's move of the order on from a replacement, written as a row of its history alone, with the key of a
   * replacement ship request written for it when the replacement leaves (#435). No event is published, as for {@link
   * #acceptQuietly}. A test of shipping a replacement itself uses the shop's address ({@code ReplacementShippingTest}).
   */
  void moveQuietly(Placed order, OrderStatus from, OrderStatus to, UserId admin) {
    UUID key =
        to == OrderStatus.REPLACEMENT_SHIPPED
            ? ReplacementShipRequestRows.write(database, order.id(), admin)
            : UUID.randomUUID();
    Instant now = Instant.now();
    // A replacement delivered today in India, as the database asks since #455.
    database.update(
        """
        INSERT INTO orders.order_status_history
            (order_id, from_status, to_status, actor, actor_id, note, move_key, at, delivered_on)
        VALUES (?, ?, ?, 'ADMIN', ?, ?, ?, ?, ?)
        """,
        order.id().value(),
        from.name(),
        to.name(),
        admin.value(),
        NOTE,
        key,
        Timestamp.from(now),
        Transitions.delivers(from, to) ? DeliveryDays.dayOf(now) : null);
  }

  /**
   * What the moves of an order left: the order's status and version, its history, the events published about it,
   * oldest first, and the audit entries published for it. Equal trails before and after mean that nothing changed.
   *
   * @param history each row as "from to mover", with "-" for the first row's missing from
   * @param events the names of the events, such as OrderPacked, once each: as the listener of the tests got them,
   *     because the shop keeps an event once for each of its listeners
   */
  record Trail(String status, long version, List<String> history, List<String> events, int auditEntries) {}

  Trail trailOf(Placed order) {
    Map<String, Object> row =
        database.queryForMap("SELECT status, version FROM orders.orders WHERE id = ?", order.id().value());
    return new Trail(
        (String) row.get("status"),
        ((Number) row.get("version")).longValue(),
        database.queryForList(
            """
            SELECT coalesce(from_status, '-') || ' ' || to_status || ' ' || actor FROM orders.order_status_history
             WHERE order_id = ? ORDER BY at, id
            """,
            String.class,
            order.id().value()),
        database.queryForList(
            """
            SELECT substring(event_type from '[A-Za-z]+$') FROM platform.event_publication
             WHERE event_type LIKE 'com.polluxkart.order.api.%' AND serialized_event LIKE ?
               AND listener_id LIKE 'test.%'
             ORDER BY publication_date, id
            """,
            String.class,
            "%" + order.id().value() + "%"),
        Objects.requireNonNull(
            database.queryForObject(
                """
                SELECT count(*) FROM platform.event_publication
                 WHERE event_type = 'com.polluxkart.audit.api.AuditEntry' AND serialized_event LIKE ?
                """,
                Integer.class,
                "%\"" + order.number() + "\"%")));
  }

  /** The trail after one more move: one more history row, version and event, and one more audit entry. */
  static Trail oneMore(Trail before, String status, String row, String event) {
    var history = new ArrayList<>(before.history());
    history.add(row);
    var events = new ArrayList<>(before.events());
    events.add(event);
    return new Trail(status, before.version() + 1, history, events, before.auditEntries() + 1);
  }

  /**
   * The shortest way along the table from a placed order to a status: none for the two that an order starts with. A
   * confirmed order starts confirmed for cash on delivery, so no way leads through the payment.
   */
  static List<Transitions.Rule> wayTo(OrderStatus status) {
    return way(status, List.of(OrderStatus.CONFIRMED, OrderStatus.PENDING_PAYMENT));
  }

  private static List<Transitions.Rule> way(OrderStatus status, List<OrderStatus> starts) {
    Map<OrderStatus, Transitions.Rule> reachedBy = new EnumMap<>(OrderStatus.class);
    var next = new ArrayDeque<OrderStatus>(starts);
    var seen = new ArrayList<>(next);
    while (!next.isEmpty()) {
      OrderStatus from = next.poll();
      for (Transitions.Rule rule : Transitions.TABLE) {
        if (rule.from() == from && !seen.contains(rule.to())) {
          seen.add(rule.to());
          reachedBy.put(rule.to(), rule);
          next.add(rule.to());
        }
      }
    }
    if (!seen.contains(status)) {
      throw new IllegalArgumentException("no way leads to " + status);
    }
    var way = new ArrayList<Transitions.Rule>();
    for (OrderStatus at = status; reachedBy.containsKey(at); at = reachedBy.get(at).from()) {
      way.add(reachedBy.get(at));
    }
    Collections.reverse(way);
    return way;
  }
}
