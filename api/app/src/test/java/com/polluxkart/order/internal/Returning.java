package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.sql.Timestamp;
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
 * Admins who record a return asked for and decline it (#151), over the addresses that the admin's page of an order
 * uses, with orders placed through the checkout, shipped as #149 ships them and delivered as #150 delivers them. The
 * ids are those of docs/design/test/issue-151-returns.md.
 */
final class Returning {

  private static final JsonMapper JSON = new JsonMapper();

  final Delivering delivering;
  final Cancelling cancelling;
  final Person admin;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Returning(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.delivering = new Delivering(shop, people, port);
    this.cancelling = delivering.cancelling;
    this.admin = delivering.admin;
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    delivering.tidyUp();
  }

  /** What the admin's page sends when the admin confirms "Record a return asked for". Null leaves a field out. */
  static Answer ask(
      Person admin, String number, @Nullable String from, @Nullable String reason, @Nullable String note, String key) {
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
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/return-request", key, body);
  }

  Answer ask(Placed order, String reason, @Nullable String note, UUID key) {
    return ask(admin, order.number(), "DELIVERED", reason, note, key.toString());
  }

  /** What the admin's page sends when the admin confirms "Decline the return". Null leaves a field out. */
  static Answer decline(Person admin, String number, @Nullable String from, @Nullable String note, String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (note != null) {
      body.put("note", note);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/return-decline", key, body);
  }

  Answer decline(Placed order, @Nullable String note, UUID key) {
    return decline(admin, order.number(), "RETURN_REQUESTED", note, key.toString());
  }

  /** An order of one phone in cash, shipped and then marked delivered by the admin's addresses. */
  Placed deliveredInCash(Shopper shopper) {
    return delivering.deliveredInCash(shopper);
  }

  /** The same, paid online. */
  Placed deliveredAndPaid(Shopper shopper) {
    Placed order = delivering.shippedAndPaid(shopper).order();
    Delivering.assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);
    return order;
  }

  /**
   * An order of one phone in cash, shipped by the admin's addresses, whose delivery is written as the row of its
   * history alone, at this moment: as if it was delivered then.
   */
  Placed deliveredAt(Shopper shopper, Instant at) {
    Placed order = delivering.shippedInCash(shopper);
    database.update(
        """
        INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, move_key, at)
        VALUES (?, 'SHIPPED', 'DELIVERED', 'ADMIN', ?, ?, ?)
        """,
        order.id().value(),
        admin.id(),
        UUID.randomUUID(),
        Timestamp.from(at));
    return order;
  }

  /** The return asked for, and its answer names the order and its moment. */
  static JsonNode assertAsked(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("askedAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /** The return declined, and its answer names the order and its moment. */
  static JsonNode assertDeclined(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("declinedAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /**
   * Everything of an order that a return asked for or declined could change, once every listener is done.
   *
   * @param moves each row of its history, as "from to mover"
   * @param asked each reason of a return asked for, the oldest first
   * @param stock where its reservation stands
   * @param refunds each refund of it
   * @param creditNotes each credit note of its invoice
   * @param askedEmails "We have your request" in the outbox
   * @param declinedEmails "We could not accept the return" in the outbox
   */
  record Facts(
      String status,
      String payment,
      List<String> moves,
      List<String> asked,
      String stock,
      List<String> refunds,
      List<String> creditNotes,
      int askedEmails,
      int declinedEmails) {}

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
            SELECT r.reason FROM orders.return_requests r JOIN orders.order_status_history h ON h.id = r.move_id
             WHERE r.order_id = ? ORDER BY h.at, h.id
            """,
            String.class,
            id),
        database.queryForObject(
            "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, row.get("reservation_id")),
        database.queryForList(
            "SELECT amount_paise || ' ' || status FROM payment.refunds WHERE order_id = ? ORDER BY requested_at, id",
            String.class,
            id),
        database.queryForList(
            """
            SELECT c.reason FROM invoice.credit_notes c JOIN invoice.invoices i ON i.id = c.invoice_id
             WHERE i.order_id = ? ORDER BY c.id
            """,
            String.class,
            id),
        emails(order, "order.return_requested/", "RETURN_REQUESTED"),
        emails(order, "order.return_declined/", "DELIVERED"));
  }

  /** The ids of the order's moves to this status, the oldest first. */
  List<UUID> movesTo(Placed order, String status) {
    return database.queryForList(
        "SELECT id FROM orders.order_status_history WHERE order_id = ? AND to_status = ? ORDER BY at, id",
        UUID.class,
        order.id().value(),
        status);
  }

  /** How many emails of this kind the outbox holds for the order: one key for each of its moves. */
  private int emails(Placed order, String key, String status) {
    return Objects.requireNonNull(
        database.queryForObject(
            """
            SELECT count(*) FROM notification.email_outbox e JOIN orders.order_status_history h
                ON e.dedupe_key = ? || h.id::text
             WHERE h.order_id = ? AND h.to_status = ?
            """,
            Integer.class,
            key,
            order.id().value(),
            status));
  }

  /** The email of this move, as it will be sent, once every listener is done. */
  OutgoingEmail askedEmailOf(UUID move) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.return_requested/" + move);
  }

  OutgoingEmail declinedEmailOf(UUID move) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.return_declined/" + move);
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return delivering.adminRead(order);
  }

  /** The statuses that the admin's answer offers for the order. */
  List<String> movesOf(Placed order) {
    return adminRead(order).required("allowedMoves").valueStream().map(JsonNode::asString).toList();
  }

  /** The day of India of a moment. */
  static LocalDate dayOf(Instant at) {
    return at.atZone(ReturnWindow.INDIA).toLocalDate();
  }
}
