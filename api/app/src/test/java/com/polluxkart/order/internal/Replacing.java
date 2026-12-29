package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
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
 * Admins who accept a return with a replacement of the same item (#403), over the address that the admin's page of an
 * order uses, with the orders of {@link Accepting}: placed through the checkout, shipped with a real invoice and a
 * consumed reservation, delivered and asked to return. The ids are those of docs/design/test/issue-403-replacement.md.
 */
final class Replacing {

  private static final JsonMapper JSON = new JsonMapper();

  final Accepting accepting;
  final Cancelling cancelling;
  final Person admin;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Replacing(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.accepting = new Accepting(shop, people, port);
    this.cancelling = accepting.cancelling;
    this.admin = accepting.admin;
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has it, for the next test. */
  void tidyUp() {
    accepting.tidyUp();
  }

  /**
   * What the admin's page sends when the admin confirms "Send a replacement". Null leaves a field out.
   *
   * @param unitsBack one number for each line of the order, in the order of its lines
   */
  static Answer replace(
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
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/return-replacement", key, body);
  }

  Answer replace(Placed order, List<@Nullable Integer> unitsBack, @Nullable String note, UUID key) {
    return replace(admin, order.number(), "RETURN_REQUESTED", unitsBack, note, key.toString());
  }

  /** Every unit of every line back on sale, without a note. */
  Answer allBack(Placed order, UUID key) {
    return replace(order, List.copyOf(accepting.quantitiesOf(order)), null, key);
  }

  /** The return accepted with a replacement, and its answer names the order and its moment. */
  static JsonNode assertReplaced(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("acceptedAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /**
   * Everything of an order that a replacement could change, once every listener is done.
   *
   * @param moves each row of its history, as "from to mover"
   * @param parcels each parcel, as its status and whether it has a moment of delivery and of coming back
   * @param invoices how many invoices it has: one, the first, which stays
   * @param creditNotes each credit note of its invoice, as its reason
   * @param stock where its first reservation, whose parcel left, stands
   * @param holding each reservation of the order that holds stock now, as "status sku units"
   * @param replacement where the reservation of its replacement stands, or "-" for none
   * @param unitsBack each movement RETURN of its units, as "sku units"
   * @param refunds each refund of it, as "amount status reason"
   * @param emails "We are sending a replacement" in the outbox
   * @param returnedEmails "We have accepted the return" in the outbox
   * @param checked what came back of each line, as "position units"
   */
  record Facts(
      String status,
      String payment,
      List<String> moves,
      List<String> parcels,
      int invoices,
      List<String> creditNotes,
      String stock,
      List<String> holding,
      String replacement,
      List<String> unitsBack,
      List<String> refunds,
      int emails,
      int returnedEmails,
      List<String> checked) {}

  Facts factsOf(Placed order) {
    Accepting.Facts accepted = accepting.factsOf(order);
    UUID id = order.id().value();
    return new Facts(
        accepted.status(),
        accepted.payment(),
        accepted.moves(),
        accepted.parcels(),
        count("SELECT count(*) FROM invoice.invoices WHERE order_id = ?", id),
        accepted.creditNotes(),
        accepted.stock(),
        database.queryForList(
            """
            SELECT r.status || ' ' || l.sku_id || ' ' || l.quantity
              FROM inventory.stock_reservations r
              JOIN inventory.stock_reservation_lines l ON l.reservation_id = r.id
             WHERE r.order_id = ? AND r.status IN ('ACTIVE', 'COMMITTED')
             ORDER BY r.created_at, l.sku_id
            """,
            String.class,
            id),
        database
            .queryForList(
                """
                SELECT r.status FROM orders.replacements x
                  JOIN inventory.stock_reservations r ON r.id = x.reservation_id
                 WHERE x.order_id = ?
                """,
                String.class,
                id)
            .stream()
            .findFirst()
            .orElse("-"),
        accepted.unitsBack(),
        accepted.refunds(),
        emailsOf(order),
        accepted.emails(),
        accepted.checked());
  }

  /** How many "We are sending a replacement" the outbox holds for the order. */
  int emailsOf(Placed order) {
    return count(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
        "order.replacement_due/" + order.id().value());
  }

  /** "We are sending a replacement", as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.replacement_due/" + order.id().value());
  }

  /** The reservations of the order in inventory, of every status, as their statuses, oldest first. */
  List<String> reservationsOf(Placed order) {
    return database.queryForList(
        "SELECT status FROM inventory.stock_reservations WHERE order_id = ? ORDER BY created_at, id",
        String.class,
        order.id().value());
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return accepting.adminRead(order);
  }

  private int count(String sql, Object argument) {
    return Objects.requireNonNull(database.queryForObject(sql, Integer.class, argument));
  }
}
