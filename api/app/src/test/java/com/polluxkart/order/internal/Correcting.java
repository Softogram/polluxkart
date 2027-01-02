package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import java.time.Duration;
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
 * Admins who correct a mistyped tracking number while its parcel is on its way (#453), over the address that the
 * admin's page of an order uses, with orders placed through the checkout and shipped by the admin's addresses, with a
 * real invoice and a real parcel, and replacements shipped as #435 ships them. The ids are those of
 * docs/design/test/issue-453-correct-tracking-number.md.
 */
final class Correcting {

  private static final JsonMapper JSON = new JsonMapper();

  final ShippingReplacements replacements;
  final Delivering delivering;
  final Shipping shipping;
  final Cancelling cancelling;
  final Person admin;
  /** A courier that the shop offers, with the tracking page of {@link Shipping#TRACKING_PAGE}. */
  final String courier;

  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Correcting(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.replacements = new ShippingReplacements(shop, people, port);
    this.delivering = replacements.accepting.delivering;
    this.shipping = delivering.shipping;
    this.cancelling = replacements.cancelling;
    this.admin = replacements.admin;
    this.courier = replacements.courier;
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    replacements.tidyUp();
  }

  /** What the admin's page sends when the admin confirms "Correct the number". Null leaves a field out. */
  static Answer correct(
      Person admin,
      String number,
      @Nullable String from,
      @Nullable String was,
      @Nullable String trackingNumber,
      String key) {
    Map<String, Object> body = new HashMap<>();
    if (from != null) {
      body.put("from", from);
    }
    if (was != null) {
      body.put("was", was);
    }
    if (trackingNumber != null) {
      body.put("trackingNumber", trackingNumber);
    }
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/tracking-number", key, body);
  }

  /** The sale's parcel of a shipped order, from the number that it left with or was corrected to. */
  Answer correct(Placed order, String was, String right, UUID key) {
    return correct(admin, order.number(), "SHIPPED", was, right, key.toString());
  }

  /** The replacement's parcel of an order whose replacement is on its way. */
  Answer correctReplacement(Placed order, String was, String right, UUID key) {
    return correct(admin, order.number(), "REPLACEMENT_SHIPPED", was, right, key.toString());
  }

  /** The correction succeeded, and answers with the order, the parcel, the moment and the parcel with the number. */
  static JsonNode assertCorrected(Answer answer, Placed order, String parcel, String right) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("parcel").asString()).isEqualTo(parcel);
    assertThat(body.required("correctedAt").isString()).isTrue();
    assertThat(body.required("shipment").required("trackingNumber").asString()).isEqualTo(right);
    assertThat(body.size()).isEqualTo(4);
    return body;
  }

  /** A shipped order of one phone in cash, whose parcel left with {@link #leftWith}, once every listener is done. */
  Placed shipped(Shopper shopper) {
    Placed order = delivering.shippedInCash(shopper);
    cancelling.paying.awaitListeners();
    return order;
  }

  /** The number that {@link Delivering#shippedInCash} gives a sale's parcel. */
  static String leftWith(Placed order) {
    return "AWB-" + order.number();
  }

  /** The number that {@link ShippingReplacements#shipped} gives a replacement's parcel. */
  static String replacementLeftWith(Placed order) {
    return "AGAIN-" + order.number();
  }

  /** The link that the couriers of these tests make of a number. */
  static String linkOf(String number) {
    return Shipping.TRACKING_PAGE.replace("{number}", number.replace(" ", "%20"));
  }

  /**
   * Everything of an order that a correction could change, once every listener is done.
   *
   * @param corrections each row of the order's corrections, as "parcel position from to admin"
   * @param shipped each row of shipping's corrections of the order's parcels, as "position from to"
   * @param parcels each parcel, the oldest first, as "tracking number status": the number that it left with
   * @param entries the audit entries of its corrections that were published
   * @param emails the emails of its corrections in the outbox
   */
  record Facts(
      String status, List<String> corrections, List<String> shipped, List<String> parcels, int entries, int emails) {}

  Facts factsOf(Placed order) {
    cancelling.paying.awaitListeners();
    UUID id = order.id().value();
    return new Facts(
        database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, id),
        database.queryForList(
            """
            SELECT parcel || ' ' || position || ' ' || from_number || ' ' || to_number || ' ' || corrected_by
              FROM orders.tracking_corrections WHERE order_id = ? ORDER BY corrected_at, parcel, position
            """,
            String.class,
            id),
        database.queryForList(
            """
            SELECT t.position || ' ' || t.from_number || ' ' || t.to_number
              FROM shipping.tracking_corrections t JOIN shipping.shipments s ON s.id = t.shipment_id
             WHERE s.order_id = ? ORDER BY s.recorded_at, t.position
            """,
            String.class,
            id),
        database.queryForList(
            """
            SELECT tracking_number || ' ' || status FROM shipping.shipments
             WHERE order_id = ? ORDER BY recorded_at, id
            """,
            String.class,
            id),
        count(
            """
            SELECT count(*) FROM platform.event_publication
             WHERE listener_id = 'audit.write' AND serialized_event::jsonb ->> 'action' = 'ORDER_TRACKING_CORRECTED'
               AND serialized_event::jsonb ->> 'subject' = ?
            """,
            order.number()),
        count(
            """
            SELECT count(*) FROM notification.email_outbox o JOIN orders.tracking_corrections c
                ON o.dedupe_key = 'order.tracking_corrected/' || c.id
             WHERE c.order_id = ?
            """,
            id));
  }

  /** The ids of the order's corrections, the oldest first. */
  List<UUID> correctionsOf(Placed order) {
    return database.queryForList(
        "SELECT id FROM orders.tracking_corrections WHERE order_id = ? ORDER BY corrected_at, parcel, position",
        UUID.class,
        order.id().value());
  }

  /** How many emails the outbox holds for the correction. */
  int emailsOf(UUID correction) {
    return count(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
        "order.tracking_corrected/" + correction);
  }

  /** The email of the correction, as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(UUID correction) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.tracking_corrected/" + correction);
  }

  /** Each audit entry of the order's corrections, once audit wrote them, as "actor admin field before after". */
  List<String> entriesOf(Placed order, int expected) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                count(
                        """
                        SELECT count(*) FROM audit.audit_log
                         WHERE action = 'ORDER_TRACKING_CORRECTED' AND subject = ?
                        """,
                        order.number())
                    == expected);
    return database.queryForList(
        """
        SELECT actor || ' ' || actor_id || ' ' || jsonb_array_length(changes) || ' ' || (changes->0->>'field') || ' '
               || (changes->0->>'before') || ' ' || (changes->0->>'after')
          FROM audit.audit_log
         WHERE action = 'ORDER_TRACKING_CORRECTED' AND subject = ?
         ORDER BY happened_at
        """,
        String.class,
        order.number());
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return delivering.adminRead(order);
  }

  private int count(String sql, Object argument) {
    return Objects.requireNonNull(database.queryForObject(sql, Integer.class, argument));
  }
}
