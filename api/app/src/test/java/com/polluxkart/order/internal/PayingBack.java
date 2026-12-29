package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Accepting.assertAccepted;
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
 * Admins who record the cash paid back of a returned order in cash (#402), over the address that the admin's page of
 * an order uses, with orders placed through the checkout in cash, shipped, delivered, their cash recorded, asked to
 * return and accepted as #401 accepts them. The ids are those of docs/design/test/issue-402-cash-paid-back.md.
 */
final class PayingBack {

  private static final JsonMapper JSON = new JsonMapper();

  /** Where the cash goes in the tests by UPI. Made up, in the form of a UPI ID. */
  static final String UPI_ID = "shopper.402@okaxis";

  /** The bank's number of a UPI payment: 12 digits. */
  static final String UPI_REFERENCE = "412345678901";

  /** Where the cash goes in the tests by bank transfer. Made up. */
  static final String ACCOUNT = "123456789012";

  static final String IFSC = "SBIN0001234";

  /** The bank's number of a bank transfer, a UTR: 16 letters and digits. */
  static final String UTR = "SBIN526363123456";

  final Accepting accepting;
  final Cancelling cancelling;
  final Person admin;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  PayingBack(ApplicationContext shop, People people, int port) {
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

  /** What the admin's page sends when the admin confirms "Record the cash paid back". */
  static Answer payBack(Person admin, String number, Map<String, ?> body, String key) {
    return admin.browser().postOnce("/api/v1/admin/orders/" + number + "/cash-payback", key, body);
  }

  /** The body of a payback by UPI. Null leaves a field out. */
  static Map<String, Object> byUpi(@Nullable Long amountPaise, @Nullable String upiId, @Nullable String reference) {
    Map<String, Object> body = new HashMap<>();
    put(body, "amountPaise", amountPaise);
    body.put("way", "UPI");
    put(body, "upiId", upiId);
    put(body, "reference", reference);
    return body;
  }

  /** The body of a payback by bank transfer. Null leaves a field out. */
  static Map<String, Object> byBank(
      @Nullable Long amountPaise, @Nullable String account, @Nullable String ifsc, @Nullable String reference) {
    Map<String, Object> body = new HashMap<>();
    put(body, "amountPaise", amountPaise);
    body.put("way", "BANK_TRANSFER");
    put(body, "accountNumber", account);
    put(body, "ifsc", ifsc);
    put(body, "reference", reference);
    return body;
  }

  /** The same body with one field more, or one field changed. */
  static Map<String, Object> with(Map<String, Object> body, String field, Object value) {
    Map<String, Object> changed = new HashMap<>(body);
    changed.put(field, value);
    return changed;
  }

  /** The same body without one field. */
  static Map<String, Object> without(Map<String, Object> body, String field) {
    Map<String, Object> changed = new HashMap<>(body);
    changed.remove(field);
    return changed;
  }

  private static void put(Map<String, Object> body, String field, @Nullable Object value) {
    if (value != null) {
      body.put(field, value);
    }
  }

  /** The whole total paid back by UPI, to {@link #UPI_ID}, with this key. */
  Answer byUpi(Placed order, UUID key) {
    return payBack(admin, order.number(), byUpi(totalOf(order), UPI_ID, UPI_REFERENCE), key.toString());
  }

  /** A returned order of one phone in cash, its cash recorded and owed back, and every listener of it done. */
  Placed owed(Shopper shopper) {
    Placed order = accepting.askedInCashCollected(shopper);
    assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);
    accepting.factsOf(order);
    return order;
  }

  /** The cash paid back recorded, and its answer names the order and its moment. */
  static JsonNode assertPaidBack(Answer answer, Placed order) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(answer.body());
    assertThat(body.required("number").asString()).isEqualTo(order.number());
    assertThat(body.required("paidBackAt").isString()).isTrue();
    assertThat(body.size()).isEqualTo(2);
    return body;
  }

  /** A refusal that says which fields are wrong, as "field code", in the order of the answer. */
  static List<String> fieldsOf(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).as(answer.body()).isEqualTo("validation_failed");
    return JSON.readTree(answer.body())
        .required("errors")
        .valueStream()
        .map(error -> error.required("field").asString() + " " + error.required("code").asString())
        .toList();
  }

  /**
   * Everything of an order that recording its payback could change, once every listener is done.
   *
   * @param paybacks each payback of it, as "amount way upi account ifsc reference admin forgotten"
   * @param audits how many audit entries of its cash paid back were published, in the record's transaction
   * @param emails "We have paid back the cash" in the outbox
   */
  record Facts(String status, String payment, List<String> paybacks, int audits, int emails) {}

  Facts factsOf(Placed order) {
    cancelling.paying.awaitListeners();
    UUID id = order.id().value();
    Map<String, Object> row =
        database.queryForMap("SELECT status, payment_status FROM orders.orders WHERE id = ?", id);
    return new Facts(
        (String) row.get("status"),
        (String) row.get("payment_status"),
        paybacksOf(order),
        Objects.requireNonNull(
            database.queryForObject(
                """
                SELECT count(*) FROM platform.event_publication
                 WHERE listener_id = 'audit.write' AND serialized_event::jsonb ->> 'action' = 'ORDER_CASH_PAID_BACK'
                   AND serialized_event::jsonb ->> 'subject' = ?
                """,
                Integer.class,
                order.number())),
        emailsOf(order));
  }

  /** Each payback of the order, as "amount way upi account ifsc reference admin forgotten". */
  List<String> paybacksOf(Placed order) {
    return database.queryForList(
        """
        SELECT amount_paise || ' ' || way || ' ' || coalesce(upi_id, '-') || ' ' || coalesce(account_number, '-')
               || ' ' || coalesce(ifsc, '-') || ' ' || reference || ' ' || paid_back_by || ' '
               || (forgotten_at IS NOT NULL)
          FROM orders.cash_paybacks WHERE order_id = ?
        """,
        String.class,
        order.id().value());
  }

  /** The payback of the order, as "amount way upi account ifsc reference admin false", kept. */
  String upiPayback(Placed order) {
    return totalOf(order) + " UPI " + UPI_ID + " - - " + UPI_REFERENCE + " " + admin.id() + " false";
  }

  /** The audit entry of the order's cash paid back, once audit wrote it. */
  Map<String, Object> auditOf(Placed order) {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    "SELECT count(*) = 1 FROM audit.audit_log WHERE action = 'ORDER_CASH_PAID_BACK' AND subject = ?",
                    Boolean.class,
                    order.number()));
    return database.queryForMap(
        """
        SELECT actor, actor_id, changes::text AS changes, happened_at,
               jsonb_array_length(changes) || ' ' || (changes->0->>'field') || ' ' || (changes->0->>'before')
                   || ' ' || (changes->0->>'after') AS change
          FROM audit.audit_log
         WHERE action = 'ORDER_CASH_PAID_BACK' AND subject = ?
        """,
        order.number());
  }

  /** How many "We have paid back the cash" the outbox holds for the order. */
  int emailsOf(Placed order) {
    return Objects.requireNonNull(
        database.queryForObject(
            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
            Integer.class,
            "order.cash_paid_back/" + order.id().value()));
  }

  /** "We have paid back the cash", as it will be sent, once every listener is done. */
  OutgoingEmail emailOf(Placed order) {
    cancelling.paying.awaitListeners();
    return new WrittenEmails(shop).of("order.cash_paid_back/" + order.id().value());
  }

  /** What the order costs its shopper, in paise. */
  long totalOf(Placed order) {
    return accepting.totalOf(order);
  }

  /** The order as the admin's page reads it. */
  JsonNode adminRead(Placed order) {
    return accepting.adminRead(order);
  }
}
