package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People.Person;
import com.polluxkart.People;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Admins who ship and deliver the replacement of a returned order (#435), over the addresses that the admin's page of an
 * order uses, with the orders of {@link Replacing}: placed through the checkout, shipped with a real invoice, delivered,
 * asked to return and accepted with a replacement of every unit. The ids are those of
 * docs/design/test/issue-435-ship-replacement.md.
 */
final class ShippingReplacements {

  private static final JsonMapper JSON = new JsonMapper();

  final Replacing replacing;
  final Accepting accepting;
  final Cancelling cancelling;
  final Person admin;
  /** A courier that the shop offers, with a tracking page. */
  final String courier;

  private final JdbcTemplate database;
  private final ApplicationContext shop;

  ShippingReplacements(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.replacing = new Replacing(shop, people, port);
    this.accepting = replacing.accepting;
    this.cancelling = replacing.cancelling;
    this.admin = replacing.admin;
    this.courier = accepting.delivering.courier;
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    replacing.tidyUp();
  }

  /** A delivered order paid online, asked to return and accepted with a replacement, once every listener is done. */
  Paid dueAndPaid(Shopper shopper) {
    Paid paid = accepting.askedAndPaid(shopper);
    Replacing.assertReplaced(replacing.allBack(paid.order(), UUID.randomUUID()), paid.order());
    cancelling.paying.awaitListeners();
    return paid;
  }

  /** The same, paid in cash at the door, whose cash was recorded. */
  Placed dueInCash(Shopper shopper) {
    Placed order = accepting.askedInCashCollected(shopper);
    Replacing.assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);
    cancelling.paying.awaitListeners();
    return order;
  }

  /** What the admin's page sends when the admin confirms "Ship the replacement". Null leaves a field out. */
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
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/replacement-shipment", key, body);
  }

  Answer ship(Placed order, String trackingNumber, UUID key) {
    return ship(admin, order.number(), "REPLACEMENT_DUE", courier, trackingNumber, key.toString());
  }

  /** The same with the number of its e-way bill (#431). */
  Answer ship(Placed order, String trackingNumber, @Nullable String ewayBillNumber, UUID key) {
    return ship(admin, order.number(), "REPLACEMENT_DUE", courier, trackingNumber, ewayBillNumber, key.toString());
  }

  /**
   * What the admin's page sends when the admin confirms "Mark the replacement as delivered", with the day that the
   * field offers first, today in India (#455).
   */
  static Answer deliver(Person admin, String number, @Nullable String from, String key) {
    return deliver(admin, number, from, Delivering.today().toString(), key);
  }

  /** The same with this day of delivery. Null leaves a field out. */
  static Answer deliver(Person admin, String number, @Nullable String from, @Nullable String on, String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (on != null) {
      body.put("deliveredOn", on);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/replacement-delivery", key, body);
  }

  Answer deliver(Placed order, UUID key) {
    return deliver(admin, order.number(), "REPLACEMENT_SHIPPED", key.toString());
  }

  /** The replacement left, and the answer names the order, its moment, its challan and its parcel. */
  static JsonNode assertShipped(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("shippedAt").isString()).isTrue();
    assertThat(body.required("challanNumber").asString()).matches("DC/\\d\\d-\\d\\d/\\d{6,}");
    assertThat(body.required("shipment").required("trackingNumber").isString()).isTrue();
    assertThat(body.size()).isEqualTo(4);
    return body;
  }

  /** The replacement was delivered, and the answer names the order, the moment of the press and the day given. */
  static JsonNode assertDelivered(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("deliveredAt").isString()).isTrue();
    assertThat(body.required("deliveredOn").asString()).matches("\\d{4}-\\d{2}-\\d{2}");
    assertThat(body.size()).isEqualTo(3);
    return body;
  }

  /** The replacement of an order that is due, shipped with a tracking number of its own. */
  JsonNode shipped(Placed order) {
    JsonNode answer = assertShipped(ship(order, "AGAIN-" + order.number(), UUID.randomUUID()), order);
    cancelling.paying.awaitListeners();
    return answer;
  }

  /**
   * Everything of an order that shipping or delivering its replacement could change, once every listener is done.
   *
   * @param moves each row of its history, as "from to mover"
   * @param parcels each parcel, the oldest first, as "tracking number status"
   * @param challans the numbers of its delivery challans
   * @param invoices how many invoices it has: one, the first, which stays
   * @param creditNotes how many credit notes took it back: none
   * @param reservations each reservation of the order, the oldest first, as its status
   * @param requests the replacement's ship request, as "tracking number"
   * @param shippedEmails "Your replacement is on its way" in the outbox
   * @param replacedEmails "Your replacement was delivered" in the outbox
   */
  record Facts(
      String status,
      String payment,
      List<String> moves,
      List<String> parcels,
      List<String> challans,
      int invoices,
      int creditNotes,
      List<String> reservations,
      List<String> requests,
      int shippedEmails,
      int replacedEmails) {}

  Facts factsOf(Placed order) {
    cancelling.paying.awaitListeners();
    UUID id = order.id().value();
    Map<String, Object> row = database.queryForMap("SELECT status, payment_status FROM orders.orders WHERE id = ?", id);
    return new Facts(
        (String) row.get("status"),
        (String) row.get("payment_status"),
        database.queryForList(
            """
            SELECT coalesce(from_status, '-') || ' ' || to_status || ' ' || actor FROM orders.order_status_history
             WHERE order_id = ? ORDER BY at, id
            """,
            String.class,
            id),
        database.queryForList(
            "SELECT tracking_number || ' ' || status FROM shipping.shipments WHERE order_id = ? ORDER BY recorded_at, id",
            String.class,
            id),
        challansOf(order),
        count("SELECT count(*) FROM invoice.invoices WHERE order_id = ?", id),
        count(
            "SELECT count(*) FROM invoice.credit_notes c JOIN invoice.invoices i ON i.id = c.invoice_id"
                + " WHERE i.order_id = ?",
            id),
        replacing.reservationsOf(order),
        database.queryForList(
            "SELECT tracking_number FROM orders.replacement_ship_requests WHERE order_id = ?", String.class, id),
        count("SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?", "order.replacement_shipped/" + id),
        count("SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?", "order.replaced/" + id));
  }

  /** The numbers of the order's delivery challans. */
  List<String> challansOf(Placed order) {
    return database.queryForList(
        "SELECT c.number FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id WHERE i.order_id = ?",
        String.class,
        order.id().value());
  }

  /** "Your replacement is on its way", as it will be sent, once every listener is done. */
  OutgoingEmail shippedEmailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.replacement_shipped/" + order.id().value());
  }

  /** "Your replacement was delivered", as it will be sent, once every listener is done. */
  OutgoingEmail replacedEmailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.replaced/" + order.id().value());
  }

  /** The reservation that the replacement's request names, or null before the request. */
  @Nullable UUID requestedStockOf(Placed order) {
    return database
        .queryForList(
            "SELECT reservation_id FROM orders.replacement_ship_requests WHERE order_id = ?",
            UUID.class,
            order.id().value())
        .stream()
        .findFirst()
        .orElse(null);
  }

  /** The reservation that held the replacement's units when its return was accepted. */
  UUID replacementStockOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT reservation_id FROM orders.replacements WHERE order_id = ?", UUID.class, order.id().value()));
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return accepting.adminRead(order);
  }

  /** The order as its shopper's page reads it. */
  static JsonNode shopperRead(Shopper shopper, Placed order) {
    Answer answer = shopper.person().browser().get("/api/v1/orders/" + order.number());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private int count(String sql, Object argument) {
    return Objects.requireNonNull(database.queryForObject(sql, Integer.class, argument));
  }
}
