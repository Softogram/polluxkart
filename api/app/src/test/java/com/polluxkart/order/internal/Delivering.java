package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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
 * Admins who mark shipped orders delivered and record the cash of orders in cash (#150), over the addresses that the
 * admin's page of an order uses, with orders placed through the checkout and shipped as #149 ships them, with a real
 * invoice and a real parcel. The ids are those of docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
final class Delivering {

  private static final JsonMapper JSON = new JsonMapper();

  final Shipping shipping;
  final Cancelling cancelling;
  final Person admin;
  final String courier;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Delivering(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.shipping = new Shipping(shop, people, port);
    this.cancelling = shipping.cancelling;
    this.admin = shipping.admin;
    this.database = shop.getBean(JdbcTemplate.class);
    this.courier = shipping.courier();
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    shipping.tidyUp();
  }

  /**
   * What the admin's page sends when the admin confirms "Mark as delivered", with the day that the field offers first,
   * today in India (#455). Null leaves the status out.
   */
  static Answer deliver(Person admin, String number, @Nullable String from, String key) {
    return deliver(admin, number, from, today().toString(), key);
  }

  /** The same with this day of delivery, such as 2027-01-02. Null leaves a field out. */
  static Answer deliver(Person admin, String number, @Nullable String from, @Nullable String on, String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (on != null) {
      body.put("deliveredOn", on);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/delivery", key, body);
  }

  /** Today in India, the last day that an admin may give as the day of a delivery. */
  static LocalDate today() {
    return DeliveryDays.dayOf(Instant.now());
  }

  Answer deliver(Placed order, UUID key) {
    return deliver(admin, order.number(), "SHIPPED", key.toString());
  }

  /** What the admin's page sends when the admin confirms "Record the cash": the key, and no body. */
  static Answer recordCash(Person admin, String number, String key) {
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/cash-collection", key, Map.of());
  }

  Answer recordCash(Placed order, UUID key) {
    return recordCash(admin, order.number(), key.toString());
  }

  /** An order of one phone in cash, packed and shipped by the admin's addresses. */
  Placed shippedInCash(Shopper shopper) {
    Placed order = shipping.packedInCash(shopper);
    assertShipped(shipping.ship(order, courier, "AWB-" + order.number(), UUID.randomUUID()), order);
    return order;
  }

  Placed shippedInCash() {
    return shippedInCash(cancelling.shopper());
  }

  /** The same, paid online. */
  Paid shippedAndPaid(Shopper shopper) {
    Paid paid = shipping.packedAndPaid(shopper);
    assertShipped(shipping.ship(paid.order(), courier, "AWB-" + paid.order().number(), UUID.randomUUID()), paid.order());
    return paid;
  }

  /** An order in cash, shipped and then marked delivered by the admin's address. */
  Placed deliveredInCash(Shopper shopper) {
    Placed order = shippedInCash(shopper);
    assertDelivered(deliver(order, UUID.randomUUID()), order);
    return order;
  }

  Placed deliveredInCash() {
    return deliveredInCash(cancelling.shopper());
  }

  /** The delivery succeeded, and answers with the order, the moment of the press and the day given (#455). */
  static JsonNode assertDelivered(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("deliveredAt").isString()).isTrue();
    assertThat(body.required("deliveredOn").asString()).matches("\\d{4}-\\d{2}-\\d{2}");
    assertThat(body.size()).isEqualTo(3);
    return body;
  }

  /** The cash was recorded, and the answer names the order and the moment. */
  static JsonNode assertCollected(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("collectedAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /**
   * Everything of an order that a delivery or a record of its cash could change, once every listener is done.
   *
   * @param payment its payment status
   * @param moves each row of its history, as "from to mover"
   * @param parcels each parcel, as its status and the moment of its delivery in microseconds, or "-"
   * @param emails "Your order was delivered" in the outbox
   * @param collections the record of its cash, as "key admin moment"
   * @param cashEntries the audit entries of its cash, as audit got them
   */
  record Facts(
      String status,
      String payment,
      List<String> moves,
      List<String> parcels,
      int emails,
      List<String> collections,
      int cashEntries) {}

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
            """
            SELECT status || ' ' || coalesce((extract(epoch FROM delivered_at) * 1000000)::bigint::text, '-')
              FROM shipping.shipments WHERE order_id = ? ORDER BY id
            """,
            String.class,
            id),
        emailsOf(order),
        database.queryForList(
            """
            SELECT collection_key || ' ' || collected_by || ' ' || (extract(epoch FROM collected_at) * 1000000)::bigint
              FROM orders.cash_collections WHERE order_id = ?
            """,
            String.class,
            id),
        cashEntriesOf(order));
  }

  /** How many "Your order was delivered" the outbox holds for the order. */
  int emailsOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
            Integer.class,
            "order.order_delivered/" + order.id().value()));
  }

  /** "Your order was delivered", as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.order_delivered/" + order.id().value());
  }

  /** How many audit entries of its cash were published for the order. */
  int cashEntriesOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            """
            SELECT count(*) FROM platform.event_publication
             WHERE listener_id = 'audit.write' AND serialized_event::jsonb ->> 'action' = 'ORDER_CASH_COLLECTED'
               AND serialized_event::jsonb ->> 'subject' = ?
            """,
            Integer.class,
            order.number()));
  }

  /** The audit entry of the order's cash, once audit wrote it. */
  Map<String, Object> cashEntryOf(Placed order) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    "SELECT count(*) = 1 FROM audit.audit_log WHERE action = 'ORDER_CASH_COLLECTED' AND subject = ?",
                    Boolean.class,
                    order.number()));
    return database.queryForMap(
        """
        SELECT actor, actor_id, changes::text AS changes, happened_at FROM audit.audit_log
         WHERE action = 'ORDER_CASH_COLLECTED' AND subject = ?
        """,
        order.number());
  }

  /** The moment of the order's move to DELIVERED, as its history keeps it. */
  Instant deliveredAtOf(Placed order) {
    return database
        .queryForObject(
            "SELECT at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'DELIVERED'",
            Timestamp.class,
            order.id().value())
        .toInstant();
  }

  /** The day of delivery that the order's move to DELIVERED keeps, as the admin gave it (#455). */
  LocalDate deliveredOnOf(Placed order) {
    return database.queryForObject(
        """
        SELECT delivered_on FROM orders.order_status_history
         WHERE order_id = ? AND from_status = 'SHIPPED' AND to_status = 'DELIVERED'
        """,
        (row, n) -> row.getObject("delivered_on", LocalDate.class),
        order.id().value());
  }

  /** The moment of the order's newest move to this status, as its history keeps it. */
  Instant enteredAtOf(Placed order, String status) {
    return database
        .queryForObject(
            "SELECT max(at) FROM orders.order_status_history WHERE order_id = ? AND to_status = ?",
            Timestamp.class,
            order.id().value(),
            status)
        .toInstant();
  }

  /** When the order's parcel was marked delivered, or null while it is on its way. */
  @Nullable Instant parcelDeliveredAtOf(Placed order) {
    Timestamp at =
        database.queryForObject(
            "SELECT delivered_at FROM shipping.shipments WHERE order_id = ?", Timestamp.class, order.id().value());
    return at == null ? null : at.toInstant();
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return shipping.adminRead(order);
  }

  /** The statuses that the admin's answer offers for the order. */
  List<String> movesOf(Placed order) {
    return adminRead(order).required("allowedMoves").valueStream().map(JsonNode::asString).toList();
  }
}
