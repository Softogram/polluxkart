package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Admins who pack and ship orders, for the tests of #149, over the addresses that the admin's page of an order uses:
 * orders placed through the checkout by {@link Cancelling}, couriers that an admin added, and the shop's tax settings
 * complete, so that shipping issues real invoices. The ids are those of docs/design/test/issue-149-pack-and-ship.md.
 *
 * <p>The invoices are issued by the shop's own clock, so they take this financial year's numbers in the shared test
 * database, one after another, and nothing ever takes one back. Every test of shipping uses the prefix of {@link
 * TaxSettingsPage#form}, because a year keeps the prefix of its first invoice.
 */
final class Shipping {

  private static final JsonMapper JSON = new JsonMapper();

  /** The page of every courier that these tests add, so that each parcel has a link. */
  static final String TRACKING_PAGE = "https://courier.example/track/{number}";

  final Cancelling cancelling;
  final Person admin;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Shipping(ApplicationContext shop, People people, int port) {
    this(shop, new Cancelling(shop, people, port), people.admin(port));
  }

  /**
   * With the orders of a test's own {@link Cancelling}, so that the test's orders and these share one phone and one
   * delivery area, and its counts of held units count these too.
   */
  Shipping(ApplicationContext shop, Cancelling cancelling, Person admin) {
    this.shop = shop;
    this.cancelling = cancelling;
    this.admin = admin;
    this.database = shop.getBean(JdbcTemplate.class);
    TaxSettingsPage.complete(admin.browser());
  }

  /** As a new shop has them, for the next test: tax settings without details, and the delivery areas. */
  void tidyUp() {
    TaxSettingsPage.asANewShopHasThem(database);
    cancelling.tidyUp();
  }

  /** A courier that the shop offers, with a tracking page, and its id. */
  String courier() {
    return courier(TRACKING_PAGE);
  }

  /** The same, with this tracking page, or none. */
  String courier(@Nullable String page) {
    Map<String, String> form = new HashMap<>();
    form.put("name", "Swift " + UUID.randomUUID().toString().substring(0, 8));
    if (page != null) {
      form.put("trackingPage", page);
    }
    Answer added = admin.browser().post("/api/v1/admin/shipping/couriers", form);
    assertThat(added.status()).as(added.body()).isEqualTo(201);
    return JSON.readTree(added.body()).required("id").asString();
  }

  /** The courier's name, as the parcel's answer and its email give it. */
  String nameOf(String courier) {
    return database.queryForObject("SELECT name FROM shipping.couriers WHERE id = ?::uuid", String.class, courier);
  }

  /** The shop no longer offers the courier for new parcels. */
  void hide(String courier) {
    Answer hidden =
        admin.browser().put("/api/v1/admin/shipping/couriers/" + courier + "/status", Map.of("status", "HIDDEN"));
    assertThat(hidden.status()).as(hidden.body()).isEqualTo(204);
  }

  /** An admin gives the courier another tracking page, as its form does. */
  void changePage(String courier, String page) {
    Answer read = admin.browser().get("/api/v1/admin/shipping/couriers/" + courier);
    JsonNode found = JSON.readTree(read.body());
    Answer changed =
        admin.browser()
            .put(
                "/api/v1/admin/shipping/couriers/" + courier + "?version=" + found.required("version").asLong(),
                Map.of("name", found.required("name").asString(), "trackingPage", page));
    assertThat(changed.status()).as(changed.body()).isEqualTo(204);
  }

  /** What the admin's page sends when the admin confirms "Mark as packed". Null leaves the field out. */
  static Answer pack(Person admin, String number, @Nullable String from, String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/packing", key, body);
  }

  Answer pack(Placed order, String from, UUID key) {
    return pack(admin, order.number(), from, key.toString());
  }

  /** What the admin's page sends when the admin confirms "Ship the order". Null leaves a field out. */
  static Answer ship(
      Person admin,
      String number,
      @Nullable String from,
      @Nullable String courier,
      @Nullable String trackingNumber,
      String key) {
    return ship(admin, number, from, courier, trackingNumber, null, key);
  }

  /** The same with the number of its e-way bill (#431). Null leaves it out. */
  static Answer ship(
      Person admin,
      String number,
      @Nullable String from,
      @Nullable String courier,
      @Nullable String trackingNumber,
      @Nullable String ewayBillNumber,
      String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (courier != null) {
      body.put("courierId", courier);
    }
    if (trackingNumber != null) {
      body.put("trackingNumber", trackingNumber);
    }
    if (ewayBillNumber != null) {
      body.put("ewayBillNumber", ewayBillNumber);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/shipment", key, body);
  }

  Answer ship(Placed order, String courier, String trackingNumber, UUID key) {
    return ship(admin, order.number(), "PACKED", courier, trackingNumber, key.toString());
  }

  /** The same with the number of its e-way bill (#431). */
  Answer ship(Placed order, String courier, String trackingNumber, @Nullable String ewayBillNumber, UUID key) {
    return ship(admin, order.number(), "PACKED", courier, trackingNumber, ewayBillNumber, key.toString());
  }

  /** A confirmed order of one phone in cash, packed by the admin's address. */
  Placed packedInCash(Cancelling.Shopper shopper) {
    Placed order = cancelling.inCash(shopper);
    assertPacked(pack(order, "CONFIRMED", UUID.randomUUID()), order);
    return order;
  }

  Placed packedInCash() {
    return packedInCash(cancelling.shopper());
  }

  /** The same, paid online. */
  Cancelling.Paid packedAndPaid(Cancelling.Shopper shopper) {
    Cancelling.Paid paid = cancelling.paid(shopper);
    assertPacked(pack(paid.order(), "CONFIRMED", UUID.randomUUID()), paid.order());
    return paid;
  }

  /** The packing succeeded, and answers with the order and its moment. */
  static JsonNode assertPacked(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("packedAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /** The shipping succeeded, and answers with the order, its moment, its invoice and its parcel. */
  static JsonNode assertShipped(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("shippedAt").isString()).isTrue();
    assertThat(body.required("invoiceNumber").asString()).matches("PK/\\d\\d-\\d\\d/\\d{6,}");
    assertThat(body.required("shipment").required("trackingNumber").isString()).isTrue();
    assertThat(body.size()).isEqualTo(4);
    return body;
  }

  /**
   * Everything of an order that shipping could change, once every listener is done.
   *
   * @param stock where its reservation stands
   * @param moves each row of its history, as "from to mover"
   * @param invoices the numbers of its invoices
   * @param shipments each parcel, as "courier's id and tracking number"
   * @param requests its ship requests, as "courier's id and tracking number"
   * @param emails "Your order is on its way" in the outbox
   */
  record Facts(
      String status,
      String stock,
      List<String> moves,
      List<String> invoices,
      List<String> shipments,
      List<String> requests,
      int emails) {}

  Facts factsOf(Placed order) {
    cancelling.paying.awaitListeners();
    UUID id = order.id().value();
    Map<String, Object> row =
        database.queryForMap("SELECT status, reservation_id FROM orders.orders WHERE id = ?", id);
    return new Facts(
        (String) row.get("status"),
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
            "SELECT number FROM invoice.invoices WHERE order_id = ? ORDER BY sequence_number", String.class, id),
        database.queryForList(
            "SELECT courier_id || ' ' || tracking_number FROM shipping.shipments WHERE order_id = ? ORDER BY id",
            String.class,
            id),
        database.queryForList(
            "SELECT courier_id || ' ' || tracking_number FROM orders.ship_requests WHERE order_id = ?",
            String.class,
            id),
        emailsOf(order));
  }

  /** How many "Your order is on its way" the outbox holds for the order. */
  int emailsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
        Integer.class,
        "order.order_shipped/" + order.id().value());
  }

  /** "Your order is on its way", as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.order_shipped/" + order.id().value());
  }

  /** How many units of the phone the shop has, held or not. */
  int onHand() {
    return database.queryForObject(
        "SELECT on_hand FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, cancelling.sku());
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    Answer answer = admin.browser().get("/api/v1/admin/orders/" + order.number());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Each row of the order's history, as "from to mover". */
  static List<String> append(List<String> before, String... more) {
    var all = new ArrayList<>(before);
    all.addAll(List.of(more));
    return all;
  }
}
