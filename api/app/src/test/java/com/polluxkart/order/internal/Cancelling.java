package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.Checkout;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.promotion.Coupons;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shoppers who cancel their own orders, for the tests of #137, and admins who cancel them, for those of #153: orders
 * placed through the checkout as the page places them, with real stock and to a real address, paid in Razorpay's window
 * at the stand-in, and the cancel that the order's page asks for. The ids are those of
 * docs/design/test/issue-137-shopper-cancels-before-packing.md and docs/design/test/issue-153-admin-cancels-with-refund.md.
 */
final class Cancelling {

  private static final JsonMapper JSON = new JsonMapper();

  /** Pincodes that no other test uses: 420000 and up, one for each test class. */
  private static final AtomicInteger NEXT = new AtomicInteger(420_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());

  /** An admin who packs and cancels orders here. Nothing reads their account. */
  static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000137"));

  /**
   * One version with stock for every order of this test, Rs 29,999. Made again for each test: every {@code Store}
   * empties the catalog, also one that another test class makes, and a version kept from before would then be off sale.
   */
  private final String sku;

  /** The phone in blue, Rs 31,999, for an order of two lines (#152). It has stock once such an order asked for it. */
  private final String blue;

  private boolean blueInStock;

  private final Store store;

  /** A shopper and their address in the area where these tests deliver. */
  record Shopper(Person person, String home) {

    UserId id() {
      return new UserId(person.id());
    }
  }

  /** An order paid online, the attempt whose money Razorpay took, and that payment at Razorpay. */
  record Paid(Placed order, UUID attempt, String razorpayPayment) {}

  /**
   * Everything of an order that a cancel could change, once every listener is done.
   *
   * @param stock where its reservation stands
   * @param moves each row of its history, as "from to mover"
   * @param refunds each refund of it, as "amount status reason"
   * @param emails "Your order is cancelled" in the outbox, for any of its moves
   */
  record Facts(
      String status, String payment, String stock, List<String> moves, List<String> refunds, int emails) {}

  final Paying paying;
  final OrderStates states;
  private final People people;
  private final int port;
  private final JdbcTemplate database;
  private final ApplicationContext shop;
  private final String pincode;

  Cancelling(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.people = people;
    this.port = port;
    this.database = shop.getBean(JdbcTemplate.class);
    this.states = shop.getBean(OrderStates.class);
    this.paying = new Paying(shop, people, port);
    this.store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    this.sku = versions.get(0);
    this.blue = versions.get(1);
    store.receive(sku, 5_000);
    this.pincode = String.valueOf(NEXT.getAndIncrement());
    shop.getBean(PincodeDirectoryApi.class)
        .importDirectory(Areas.file(pincode + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    shop.getBean(DeliveryAreas.class)
        .add(
            AREAS_ADMIN,
            Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true),
            AreaPlace.FIRST);
  }

  /** As a new shop has them, for the next test. */
  void tidyUp() {
    Areas.asANewShopHasThem(database);
  }

  /** A new shopper with an address in Lucknow, where cash is offered. */
  Shopper shopper() {
    Person person = people.shopper(port);
    return new Shopper(person, address(person.browser(), "UTTAR_PRADESH", pincode));
  }

  /** An order of one phone, placed through the checkout, paid in cash on delivery, and its stock committed. */
  Placed inCash(Shopper shopper) {
    Placed order = placedBy(shopper, "CASH_ON_DELIVERY");
    paying.awaitListeners();
    return order;
  }

  /** An order of one phone, placed through the checkout to be paid online, which waits for its payment. */
  Placed waiting(Shopper shopper) {
    return placedBy(shopper, "ONLINE");
  }

  /** The same, which the shopper paid in Razorpay's window, and the shop confirmed. */
  Paid paid(Shopper shopper) {
    Placed order = waiting(shopper);
    Report report = Paying.paid(paying.begin(shopper.person(), order));
    Paying.assertPaid(Paying.check(shopper.person(), order, report));
    paying.awaitListeners();
    return new Paid(order, attemptOf(order, 1), report.payment());
  }

  /**
   * An order of two lines, two black phones and one blue one, placed through the checkout to be paid online, which the
   * shopper paid in Razorpay's window and the shop confirmed (#152). The checkout lists the newest line first, so the
   * blue one is the first line.
   */
  Paid paidWithTwoLines(Shopper shopper) {
    if (!blueInStock) {
      store.receive(blue, 1_000);
      blueInStock = true;
    }
    var browser = shopper.person().browser();
    add(browser, sku, 2);
    add(browser, blue, 1);
    long total = totalOf(browser, shopper.home(), "ONLINE");
    JsonNode placed = placed(place(browser, UUID.randomUUID().toString(), shopper.home(), "ONLINE", total));
    String number = placed.required("number").asString();
    Placed order = new Placed(new OrderId(idOf(database, number)), number, shopper.id());
    Report report = Paying.paid(paying.begin(shopper.person(), order));
    Paying.assertPaid(Paying.check(shopper.person(), order, report));
    paying.awaitListeners();
    return new Paid(order, attemptOf(order, 1), report.payment());
  }

  /**
   * A phone of its own, on sale in black at this price with units in stock, for the tests of e-way bills (#431), whose
   * parcels are worth exactly what a test needs. Answers with the id of its black version.
   */
  String phoneAt(long pricePaise) {
    String name = "Galaxy E" + UUID.randomUUID().toString().substring(0, 8);
    String black = store.phone(name).get(0);
    String code = name.toUpperCase(java.util.Locale.ROOT).replace(' ', '-') + "-BK";
    store.repriceAtMrp(store.productOf(black, database), black, code, pricePaise, "Black");
    store.receive(black, 100);
    return black;
  }

  /** An order of this many units of this version, placed through the checkout and paid online, which the shop confirmed. */
  Paid paid(Shopper shopper, String version, int units) {
    var browser = shopper.person().browser();
    add(browser, version, units);
    long total = totalOf(browser, shopper.home(), "ONLINE");
    JsonNode placed = placed(place(browser, UUID.randomUUID().toString(), shopper.home(), "ONLINE", total));
    String number = placed.required("number").asString();
    Placed order = new Placed(new OrderId(idOf(database, number)), number, shopper.id());
    Report report = Paying.paid(paying.begin(shopper.person(), order));
    Paying.assertPaid(Paying.check(shopper.person(), order, report));
    paying.awaitListeners();
    return new Paid(order, attemptOf(order, 1), report.payment());
  }

  /** The blue version of the phone, which only an order of two lines holds. */
  String blue() {
    return blue;
  }

  /** The id of the order's attempt at payment, counted from 1. */
  UUID attemptOf(Placed order, int attempt) {
    return database.queryForObject(
        "SELECT id FROM payment.payments WHERE order_id = ? AND attempt = ?",
        UUID.class,
        order.id().value(),
        attempt);
  }

  /** The same, with Rs 1,000 off by a new coupon that an admin made for it (#144). */
  Placed waitingWithCoupon(Shopper shopper) {
    String code = Coupons.newCode();
    Coupons.add(people.admin(port).browser(), code, Coupons.fixed(100_000L));
    var browser = shopper.person().browser();
    add(browser, sku, 1);
    long total =
        Checkout.quote(browser, shopper.home(), "ONLINE", code).required("totalPaise").asLong();
    JsonNode order =
        placed(Checkout.place(browser, UUID.randomUUID().toString(), shopper.home(), "ONLINE", total, code));
    String number = order.required("number").asString();
    return new Placed(new OrderId(idOf(database, number)), number, shopper.id());
  }

  private Placed placedBy(Shopper shopper, String paymentMethod) {
    add(shopper.person().browser(), sku, 1);
    long total = totalOf(shopper.person().browser(), shopper.home(), paymentMethod);
    JsonNode order =
        placed(place(shopper.person().browser(), UUID.randomUUID().toString(), shopper.home(), paymentMethod, total));
    String number = order.required("number").asString();
    return new Placed(new OrderId(idOf(database, number)), number, shopper.id());
  }

  /** What the order's page sends when the shopper confirms the dialog. */
  static Answer cancel(Person shopper, String number, @Nullable String from, String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    return shopper.browser().postOnce("/api/v1/orders/" + number + "/cancellation", key, body);
  }

  static Answer cancel(Shopper shopper, Placed order, String from, UUID key) {
    return cancel(shopper.person(), order.number(), from, key.toString());
  }

  /** What the admin's page of the order sends when the admin confirms its dialog (#153). Null leaves a field out. */
  static Answer cancelAsAdmin(
      Person admin,
      String number,
      @Nullable String from,
      @Nullable String reason,
      @Nullable String note,
      String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (reason != null) {
      body.put("reason", reason);
    }
    if (note != null) {
      body.put("note", note);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/cancellation", key, body);
  }

  /** An admin cancels it, as the shop's address does, and what follows the cancel runs after it (#153). */
  Moved adminCancels(Placed order, OrderStatus from, CancelReason reason) {
    return states.move(
        new Move(
            order.id(),
            from,
            OrderStatus.CANCELLED,
            Mover.admin(ADMIN),
            "The shopper asked us to.",
            reason,
            UUID.randomUUID()));
  }

  /** The cancel succeeded, and answers with the order and its moment. */
  static JsonNode assertCancelled(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("cancelledAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /** The order as its page reads it. */
  static JsonNode read(Shopper shopper, Placed order) {
    Answer answer = shopper.person().browser().get("/api/v1/orders/" + order.number());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** An admin packs it. */
  Moved pack(Placed order) {
    return states.move(
        new Move(order.id(), OrderStatus.CONFIRMED, OrderStatus.PACKED, Mover.admin(ADMIN), null, UUID.randomUUID()));
  }

  Facts factsOf(Placed order) {
    paying.awaitListeners();
    UUID id = order.id().value();
    Map<String, Object> row =
        database.queryForMap("SELECT status, payment_status, reservation_id FROM orders.orders WHERE id = ?", id);
    return new Facts(
        (String) row.get("status"),
        (String) row.get("payment_status"),
        database.queryForObject(
            "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, row.get("reservation_id")),
        database.queryForList(
            """
            SELECT coalesce(from_status, '-') || ' ' || to_status || ' ' || actor FROM orders.order_status_history
             WHERE order_id = ? ORDER BY at, id
            """,
            String.class,
            id),
        database.queryForList(
            "SELECT amount_paise || ' ' || status || ' ' || reason FROM payment.refunds WHERE order_id = ?"
                + " ORDER BY requested_at, id",
            String.class,
            id),
        database.queryForObject(
            """
            SELECT count(*) FROM notification.email_outbox
             WHERE dedupe_key IN (SELECT 'order.order_cancelled/' || id FROM orders.order_status_history
                                   WHERE order_id = ?)
            """,
            Integer.class,
            id));
  }

  /** The move that cancelled the order. */
  UUID cancelOf(Placed order) {
    return database.queryForObject(
        "SELECT id FROM orders.order_status_history WHERE order_id = ? AND to_status = 'CANCELLED'",
        UUID.class,
        order.id().value());
  }

  /** "Your order is cancelled", as it will be sent. */
  OutgoingEmail emailOf(Placed order) {
    return new WrittenEmails(shop).of("order.order_cancelled/" + cancelOf(order));
  }

  /** The version of the phone that every order of these tests holds. */
  String sku() {
    return sku;
  }

  /** How many units of the phone are free to be held: in the shop, and held by no order. */
  int free() {
    return database.queryForObject(
        "SELECT on_hand - reserved FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  /** An admin writes off units of the phone until exactly this many are free (#144). */
  void leaveFree(int units) {
    int free = free();
    if (free > units) {
      store.lose(sku, free - units);
    } else if (free < units) {
      store.receive(sku, units - free);
    }
    assertThat(free()).isEqualTo(units);
  }

  /** How many units of the phone are held by orders, of all the orders of these tests. */
  int held() {
    return database.queryForObject(
        "SELECT reserved FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  /** The keys with which payment was asked to refund the order. */
  List<UUID> refundKeysOf(Placed order) {
    return database.queryForList(
        "SELECT idempotency_key FROM payment.refunds WHERE order_id = ? ORDER BY requested_at, id",
        UUID.class,
        order.id().value());
  }

  /** How often the listener got an event of the order. */
  int published(String listener, Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        Integer.class,
        listener,
        "%" + order.id().value() + "%");
  }

  /** The audit entry of a move: its id is the move's. */
  Map<String, Object> auditOf(UUID move) {
    return database.queryForMap("SELECT actor, actor_id, action, subject FROM audit.audit_log WHERE id = ?", move);
  }
}
