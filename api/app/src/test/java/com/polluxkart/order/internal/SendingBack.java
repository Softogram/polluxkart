package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Shipping.assertPacked;
import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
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
 * Admins who record that a shipped order came back to the shop undelivered (#152), over the address that the admin's
 * page of an order uses, with orders placed through the checkout and shipped as #149 ships them, with a real invoice,
 * a real parcel and a consumed reservation. The ids are those of docs/design/test/issue-152-returned-to-origin.md.
 */
final class SendingBack {

  private static final JsonMapper JSON = new JsonMapper();

  final Delivering delivering;
  final Shipping shipping;
  final Cancelling cancelling;
  final Person admin;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  SendingBack(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.delivering = new Delivering(shop, people, port);
    this.shipping = delivering.shipping;
    this.cancelling = delivering.cancelling;
    this.admin = delivering.admin;
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    delivering.tidyUp();
  }

  /**
   * What the admin's page sends when the admin confirms "Record as come back". Null leaves a field out.
   *
   * @param unitsBack one number for each line of the order, in the order of its lines
   */
  static Answer sendBack(
      Person admin,
      String number,
      @Nullable String from,
      @Nullable List<@Nullable Integer> unitsBack,
      @Nullable String note,
      String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (unitsBack != null) {
      body.put("unitsBack", unitsBack);
    }
    if (note != null) {
      body.put("note", note);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/return-to-origin", key, body);
  }

  Answer sendBack(Placed order, List<@Nullable Integer> unitsBack, @Nullable String note, UUID key) {
    return sendBack(admin, order.number(), "SHIPPED", unitsBack, note, key.toString());
  }

  /** Every unit of every line back on sale, without a note. */
  Answer allBack(Placed order, UUID key) {
    return sendBack(order, List.copyOf(quantitiesOf(order)), null, key);
  }

  /** An order of one phone in cash, packed and shipped by the admin's addresses. */
  Placed shippedInCash(Shopper shopper) {
    return delivering.shippedInCash(shopper);
  }

  /** The same, paid online. */
  Paid shippedAndPaid(Shopper shopper) {
    return delivering.shippedAndPaid(shopper);
  }

  /**
   * An order of two lines paid online, two black phones and one blue one, packed and shipped by the admin's addresses.
   * It is worth more than Rs 50,000, so it leaves with an e-way bill (#431).
   */
  Paid shippedWithTwoLines(Shopper shopper) {
    Paid paid = cancelling.paidWithTwoLines(shopper);
    Placed order = paid.order();
    assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    assertShipped(
        shipping.ship(order, delivering.courier, "AWB-" + order.number(), TypedEwayBills.next(), UUID.randomUUID()),
        order);
    return paid;
  }

  /** The recording succeeded, and answers with the order and its moment. */
  static JsonNode assertSentBack(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("sentBackAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /**
   * Everything of an order that its coming back could change, once every listener is done.
   *
   * @param moves each row of its history, as "from to mover"
   * @param parcels each parcel, as its status and whether it has a moment of delivery and of coming back
   * @param creditNotes each credit note of its invoice, as its reason
   * @param stock where its reservation stands
   * @param unitsBack each movement RTO of its units, as "sku units"
   * @param refunds each refund of it, as "amount status reason"
   * @param emails "Your order came back to us" in the outbox
   * @param checked what came back of each line, as "position units"
   */
  record Facts(
      String status,
      String payment,
      List<String> moves,
      List<String> parcels,
      List<String> creditNotes,
      String stock,
      List<String> unitsBack,
      List<String> refunds,
      int emails,
      List<String> checked) {}

  Facts factsOf(Placed order) {
    cancelling.paying.awaitListeners();
    UUID id = order.id().value();
    Map<String, Object> row =
        database.queryForMap("SELECT status, payment_status, reservation_id FROM orders.orders WHERE id = ?", id);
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
            SELECT status || ' ' || (delivered_at IS NOT NULL) || ' ' || (sent_back_at IS NOT NULL)
              FROM shipping.shipments WHERE order_id = ? ORDER BY id
            """,
            String.class,
            id),
        database.queryForList(
            """
            SELECT c.reason FROM invoice.credit_notes c JOIN invoice.invoices i ON i.id = c.invoice_id
             WHERE i.order_id = ? ORDER BY c.id
            """,
            String.class,
            id),
        database.queryForObject(
            "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, row.get("reservation_id")),
        database.queryForList(
            """
            SELECT sku_id || ' ' || delta_on_hand FROM inventory.stock_movements
             WHERE order_id = ? AND reason = 'RTO' ORDER BY id
            """,
            String.class,
            id),
        database.queryForList(
            "SELECT amount_paise || ' ' || status || ' ' || reason FROM payment.refunds WHERE order_id = ?"
                + " ORDER BY requested_at, id",
            String.class,
            id),
        emailsOf(order),
        database.queryForList(
            "SELECT position || ' ' || units_back FROM orders.sent_back_lines WHERE order_id = ? ORDER BY position",
            String.class,
            id));
  }

  /** How many units each line of the order sold, in the order of its lines. */
  List<Integer> quantitiesOf(Placed order) {
    return database.queryForList(
        "SELECT quantity FROM orders.order_items WHERE order_id = ? ORDER BY position", Integer.class, order.id().value());
  }

  /** The version of each line of the order, in the order of its lines. */
  List<String> skusOf(Placed order) {
    return database.queryForList(
        "SELECT sku_id::text FROM orders.order_items WHERE order_id = ? ORDER BY position",
        String.class,
        order.id().value());
  }

  /** How many units of a version the shop has, held or not. */
  int onHand(String sku) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT on_hand FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, sku));
  }

  /** How many "Your order came back to us" the outbox holds for the order. */
  int emailsOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
            Integer.class,
            "order.order_sent_back/" + order.id().value()));
  }

  /** "Your order came back to us", as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.order_sent_back/" + order.id().value());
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
