package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.PayingBack.ACCOUNT;
import static com.polluxkart.order.internal.PayingBack.IFSC;
import static com.polluxkart.order.internal.PayingBack.UPI_ID;
import static com.polluxkart.order.internal.PayingBack.UPI_REFERENCE;
import static com.polluxkart.order.internal.PayingBack.UTR;
import static com.polluxkart.order.internal.PayingBack.assertPaidBack;
import static com.polluxkart.order.internal.PayingBack.byBank;
import static com.polluxkart.order.internal.PayingBack.byUpi;
import static com.polluxkart.order.internal.PayingBack.fieldsOf;
import static com.polluxkart.order.internal.PayingBack.payBack;
import static com.polluxkart.order.internal.PayingBack.with;
import static com.polluxkart.order.internal.PayingBack.without;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.PayingBack.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An admin records the cash paid back of a returned order in cash (#402), over the address of the admin's page of the
 * order, with orders placed through the checkout in cash, delivered, their cash recorded, asked to return and accepted.
 * The email follows the record, so every check of it waits for the listeners. The ids are those of
 * docs/design/test/issue-402-cash-paid-back.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class CashPaybackTest {

  private static final JsonMapper JSON = new JsonMapper();

  private static final String DELETION = "/api/v1/me/deletion";

  private static final String[] ANY_OTHER = {"catalog", "inventory", "cart", "media", "promotion", "shipping", "audit"};

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private Statements statements;

  private PayingBack paying;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    paying = new PayingBack(shop, people, port);
    shopper = paying.cancelling.shopper();
    admin = paying.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    paying.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * P1: the whole cash of a returned order paid back by UPI: one record with where it went, the payment REFUNDED in the
   * record's transaction, one audit entry by the admin, and one email that names the amount, the way and the bank's
   * reference. Where it went stands in the record alone: never in the email, an event, the audit log or a log line.
   */
  @Test
  void theCashOfAReturnedOrderIsPaidBackByUpiOnce(CapturedOutput output) {
    Placed order = paying.owed(shopper);

    JsonNode recorded = assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);

    assertThat(paymentOf(order)).as("in the record's transaction, before any listener").isEqualTo("REFUNDED");
    assertThat(paying.factsOf(order))
        .isEqualTo(new Facts("RETURNED", "REFUNDED", List.of(paying.upiPayback(order)), 1, 1));
    Instant at = Instant.parse(recorded.required("paidBackAt").asString());
    assertThat(
            database
                .queryForObject(
                    "SELECT paid_back_at FROM orders.cash_paybacks WHERE order_id = ?",
                    Timestamp.class,
                    order.id().value())
                .toInstant())
        .isEqualTo(at);
    Map<String, Object> entry = paying.auditOf(order);
    assertThat(entry).containsEntry("actor", "ADMIN").containsEntry("actor_id", admin.id());
    assertThat(entry).containsEntry("change", "1 ORDER_PAYMENT_STATUS REFUND_PENDING REFUNDED");
    assertThat((String) entry.get("changes")).doesNotContain(UPI_ID);
    assertThat(((Timestamp) entry.get("happened_at")).toInstant()).isEqualTo(at);
    OutgoingEmail email = paying.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("We have paid back the cash of order " + order.number());
    assertThat(email.text())
        .startsWith("We have paid back ₹")
        .contains(
            ", the cash that you paid on delivery for order "
                + order.number()
                + ", by UPI.\n\nThe bank's reference of the payment is "
                + UPI_REFERENCE
                + ". Your bank's statement shows the same number.")
        .contains("/account/orders/" + order.number())
        .doesNotContain(UPI_ID, "bank transfer");
    assertThat(email.html()).doesNotContain(UPI_ID);
    assertThat(paying.cancelling.published("order.cash_paid_back_email", order)).isOne();
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM platform.event_publication WHERE serialized_event LIKE ?",
                Integer.class,
                "%" + UPI_ID + "%"))
        .as("no event names where the money went")
        .isZero();
    assertThat(Logs.withEvent(output, "order_cash_paid_back"))
        .filteredOn(line -> line.toString().contains(order.id().value().toString()))
        .hasSize(1);
    Logs.assertNeverMention(output, UPI_ID);
  }

  /**
   * P2: a bank transfer, typed with spaces at the ends and in small letters: the record keeps it trimmed, the IFSC and
   * the reference in capitals, and the email says "by bank transfer" and names neither the account nor the IFSC.
   */
  @Test
  void aBankTransferIsKeptTrimmedAndInCapitals() {
    Placed order = paying.owed(shopper);
    long total = paying.totalOf(order);

    assertPaidBack(
        payBack(
            admin,
            order.number(),
            byBank(total, "  " + ACCOUNT + " ", " sbin0001234", UTR.toLowerCase() + "\t"),
            key()),
        order);

    Facts facts = paying.factsOf(order);
    assertThat(facts.paybacks())
        .containsExactly(total + " BANK_TRANSFER - " + ACCOUNT + " " + IFSC + " " + UTR + " " + admin.id() + " false");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    OutgoingEmail email = paying.emailOf(order);
    assertThat(email.text())
        .contains(", by bank transfer.\n\nThe bank's reference of the payment is " + UTR + ".")
        .doesNotContain(ACCOUNT, IFSC, "by UPI");
    assertThat(email.html()).doesNotContain(ACCOUNT, IFSC);
  }

  /**
   * P3: only the cash that a returned order in cash owes is paid back: an order in cash that is placed, delivered with
   * its cash recorded, asked to return, came back undelivered or was cancelled owes none, and an order paid online is
   * refunded through Razorpay. Nothing changes.
   */
  @Test
  void onlyCashThatIsOwedIsPaidBack() {
    Placed placed = paying.cancelling.inCash(shopper);
    Placed delivered = paying.accepting.delivering.deliveredInCash(shopper);
    Delivering.assertCollected(paying.accepting.delivering.recordCash(delivered, UUID.randomUUID()), delivered);
    Placed asked = paying.accepting.askedInCashCollected(shopper);
    OrderWalk walk = new OrderWalk(database, transactions, states);
    Placed sentBack = walk.at(OrderStatus.RTO, true, shopper.id(), Cancelling.ADMIN);
    Placed cancelled = walk.at(OrderStatus.CANCELLED, true, shopper.id(), Cancelling.ADMIN);
    Placed online = paying.accepting.askedAndPaid(shopper).order();
    Accepting.assertAccepted(paying.accepting.allBack(online, UUID.randomUUID()), online);

    for (Placed order : List.of(placed, delivered, asked, sentBack, cancelled)) {
      Facts before = paying.factsOf(order);

      assertRefused(paying.byUpi(order, UUID.randomUUID()), 409, "cash_not_owed");

      assertThat(paying.factsOf(order)).as(order.number()).isEqualTo(before);
      assertThat(before.paybacks()).isEmpty();
    }
    Facts refunded = paying.factsOf(online);
    assertThat(refunded.payment()).isEqualTo("REFUNDED");
    assertRefused(paying.byUpi(online, UUID.randomUUID()), 409, "not_paid_in_cash");
    assertThat(paying.factsOf(online)).isEqualTo(refunded);
  }

  /**
   * P4: an amount other than the order's whole total is refused, also a rupee more, and nothing changes. The same key
   * then records the whole total, because nothing was recorded with it.
   */
  @Test
  void anAmountOtherThanTheWholeTotalIsRefused() {
    Placed order = paying.owed(shopper);
    long total = paying.totalOf(order);
    Facts before = paying.factsOf(order);
    String key = key();

    for (long amount : List.of(total - 1, total + 100, total / 10, 1L)) {
      assertRefused(
          payBack(admin, order.number(), byUpi(amount, UPI_ID, UPI_REFERENCE), key), 400, "payback_amount_wrong");
    }

    assertThat(paying.factsOf(order)).isEqualTo(before);
    assertPaidBack(payBack(admin, order.number(), byUpi(total, UPI_ID, UPI_REFERENCE), key), order);
    assertThat(paying.factsOf(order).paybacks()).containsExactly(paying.upiPayback(order));
  }

  /**
   * P5: the same press again gets the first answer and changes nothing, also with spaces at the ends of the UPI ID.
   * The same key with another amount, way, UPI ID or reference, or for another order, is refused,
   * and another key gets that the cash is paid back already.
   */
  @Test
  void theSamePressAgainGetsItsFirstAnswer() {
    Placed order = paying.owed(shopper);
    Placed other = paying.owed(paying.cancelling.shopper());
    long total = paying.totalOf(order);
    String key = key();
    Map<String, Object> body = byUpi(total, UPI_ID, UPI_REFERENCE);
    Answer first = payBack(admin, order.number(), body, key);
    assertPaidBack(first, order);
    Facts paid = paying.factsOf(order);
    Facts owed = paying.factsOf(other);

    Answer again = payBack(admin, order.number(), body, key);
    Answer typedAgain = payBack(admin, order.number(), with(body, "upiId", " " + UPI_ID + " "), key);

    assertThat(again.status()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(typedAgain.body()).isEqualTo(first.body());
    for (Map<String, Object> changed :
        List.of(
            with(body, "amountPaise", total + 1),
            with(body, "upiId", "someone.else@okaxis"),
            with(body, "reference", "412345678902"),
            byBank(total, ACCOUNT, IFSC, UPI_REFERENCE))) {
      assertRefused(payBack(admin, order.number(), changed, key), 400, "payback_key_reused");
    }
    assertRefused(
        payBack(admin, other.number(), byUpi(paying.totalOf(other), UPI_ID, UPI_REFERENCE), key),
        400,
        "payback_key_reused");
    assertRefused(paying.byUpi(order, UUID.randomUUID()), 409, "cash_paid_back_already");
    assertThat(paying.factsOf(order)).isEqualTo(paid);
    assertThat(paid.emails()).isOne();
    assertThat(paid.audits()).isOne();
    assertThat(paying.factsOf(other)).isEqualTo(owed);
    assertThat(paying.cancelling.published("order.cash_paid_back_email", order)).isOne();
  }

  /**
   * P6: a field that is missing, out of its form, or of the other way, and a request without its key, is refused with
   * the field, and nothing changes.
   */
  @Test
  void detailsThatDoNotFitTheirWayChangeNothing() {
    Placed order = paying.owed(shopper);
    long total = paying.totalOf(order);
    Facts before = paying.factsOf(order);
    Map<String, Object> upi = byUpi(total, UPI_ID, UPI_REFERENCE);
    Map<String, Object> bank = byBank(total, ACCOUNT, IFSC, UTR);
    List<Map.Entry<Map<String, Object>, List<String>>> refused = new ArrayList<>();
    refused.add(Map.entry(without(upi, "amountPaise"), List.of("amountPaise required")));
    refused.add(Map.entry(with(upi, "amountPaise", 0), List.of("amountPaise out_of_range")));
    refused.add(Map.entry(without(upi, "upiId"), List.of("upiId invalid")));
    refused.add(Map.entry(with(upi, "upiId", "   "), List.of("upiId invalid_format", "upiId invalid")));
    refused.add(Map.entry(with(upi, "upiId", "shopper.402"), List.of("upiId invalid_format")));
    refused.add(Map.entry(with(upi, "upiId", "a@b"), List.of("upiId invalid_format")));
    refused.add(Map.entry(with(upi, "accountNumber", ACCOUNT), List.of("accountNumber invalid")));
    refused.add(Map.entry(with(upi, "ifsc", IFSC), List.of("ifsc invalid")));
    refused.add(Map.entry(without(upi, "reference"), List.of("reference required")));
    refused.add(Map.entry(with(upi, "reference", "41234"), List.of("reference invalid_format")));
    refused.add(Map.entry(with(upi, "reference", "4123-4567-8901"), List.of("reference invalid_format")));
    refused.add(Map.entry(with(upi, "reference", "4".repeat(36)), List.of("reference invalid_format")));
    refused.add(Map.entry(without(bank, "ifsc"), List.of("ifsc invalid")));
    refused.add(Map.entry(without(bank, "accountNumber"), List.of("accountNumber invalid")));
    refused.add(Map.entry(with(bank, "accountNumber", "12345678"), List.of("accountNumber invalid_format")));
    refused.add(Map.entry(with(bank, "accountNumber", "1234567890123456789"), List.of("accountNumber invalid_format")));
    refused.add(Map.entry(with(bank, "ifsc", "SBIN1001234"), List.of("ifsc invalid_format")));
    refused.add(Map.entry(with(bank, "upiId", UPI_ID), List.of("upiId invalid")));
    refused.add(Map.entry(without(upi, "way"), List.of("way required")));

    for (Map.Entry<Map<String, Object>, List<String>> each : refused) {
      assertThat(fieldsOf(payBack(admin, order.number(), each.getKey(), key())))
          .as("%s", each.getKey())
          .containsExactlyInAnyOrderElementsOf(each.getValue());
    }
    String path = "/api/v1/admin/orders/" + order.number() + "/cash-payback";
    assertThat(fieldsOf(admin.browser().post(path, upi))).containsExactly("Idempotency-Key required");
    assertThat(payBack(admin, order.number(), with(upi, "way", "CHEQUE"), key()).status()).isEqualTo(400);
    assertThat(admin.browser().postOnce(path, "not-a-key", upi).status()).isEqualTo(400);

    assertThat(paying.factsOf(order)).isEqualTo(before);
  }

  /** P7: a number that no order has. */
  @Test
  void anOrderThatDoesNotExistIsNotFound() {
    assertRefused(
        payBack(admin, "PK0001-99999", byUpi(100L, UPI_ID, UPI_REFERENCE), key()), 404, "order_not_found");
  }

  /** P8: only an admin who entered the code records a payback. */
  @Test
  void onlyAnAdminWithTheCodeRecordsAPayback() {
    Placed order = paying.owed(shopper);
    Facts before = paying.factsOf(order);
    Map<String, Object> body = byUpi(paying.totalOf(order), UPI_ID, UPI_REFERENCE);
    String key = key();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(payBack(who, order.number(), body, key).status()).isEqualTo(403);
    }
    assertThat(
            new Browser(port)
                .postOnce("/api/v1/admin/orders/" + order.number() + "/cash-payback", key, body)
                .status())
        .isEqualTo(401);
    assertThat(paying.factsOf(order)).isEqualTo(before);
  }

  /**
   * P9: a shopper whose cash is owed cannot delete the account, and can once it is paid back. Where the money went is
   * forgotten then, at the moment of the deletion, and only for that account: what was sent, how, the bank's reference,
   * the admin and the moment stay with the order, and the admin's page says that it was forgotten.
   */
  @Test
  void theAccountGoesOnceTheCashIsBackAndWhereItWentIsForgotten(CapturedOutput output) {
    Placed order = paying.owed(shopper);
    Shopper rahul = paying.cancelling.shopper();
    Placed his = paying.owed(rahul);
    long total = paying.totalOf(order);
    assertRefused(delete(shopper.person().browser()), 409, "orders_not_finished");
    assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);
    assertPaidBack(
        payBack(admin, his.number(), byBank(paying.totalOf(his), ACCOUNT, IFSC, UTR), key()), his);
    paying.factsOf(order);
    List<String> hisBefore = paying.paybacksOf(his);

    assertThat(delete(shopper.person().browser()).status()).isEqualTo(204);

    Facts facts = paying.factsOf(order);
    assertThat(facts.paybacks())
        .containsExactly(total + " UPI - - - " + UPI_REFERENCE + " " + admin.id() + " true");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    Map<String, Object> row =
        database.queryForMap(
            """
            SELECT p.forgotten_at, u.deleted_at FROM orders.cash_paybacks p
              JOIN orders.orders o ON o.id = p.order_id JOIN identity.users u ON u.id = o.user_id
             WHERE p.order_id = ?
            """,
            order.id().value());
    assertThat(row.get("forgotten_at")).as("the moment of the deletion").isEqualTo(row.get("deleted_at"));
    assertThat(paying.paybacksOf(his)).as("another account keeps its own").isEqualTo(hisBefore);
    assertThat(hisBefore).singleElement().asString().contains(ACCOUNT, IFSC, " false");
    JsonNode read = paying.adminRead(order).required("cashPayback");
    assertThat(read.required("upiId").isNull()).isTrue();
    assertThat(read.required("accountNumber").isNull()).isTrue();
    assertThat(read.required("ifsc").isNull()).isTrue();
    assertThat(read.required("reference").asString()).isEqualTo(UPI_REFERENCE);
    assertThat(read.required("amountPaise").asLong()).isEqualTo(total);
    assertThat(Instant.parse(read.required("forgottenAt").asString()))
        .isEqualTo(((Timestamp) row.get("deleted_at")).toInstant());
    assertThat(Logs.withEvent(output, "cash_paybacks_forgotten"))
        .filteredOn(line -> line.toString().contains(shopper.id().value().toString()))
        .hasSize(1);
    Logs.assertNeverMention(output, UPI_ID, ACCOUNT);
  }

  /**
   * P10: the shopper's copy of their data (#166) holds their payback, with where it went, and another shopper's copy
   * holds nothing of it.
   */
  @Test
  void theShoppersCopyHoldsTheirOwnPaybackAlone() {
    Placed order = paying.owed(shopper);
    Shopper rahul = paying.cancelling.shopper();
    assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);
    paying.factsOf(order);

    JsonNode mine = export(shopper.person().browser());
    JsonNode his = export(rahul.person().browser());

    assertThat(mine.required("cashPaybacks"))
        .singleElement()
        .satisfies(
            payback -> {
              assertThat(payback.propertyNames())
                  .containsExactly(
                      "order", "amount", "way", "upiId", "accountNumber", "ifsc", "reference", "paidBackAt");
              assertThat(payback.required("order").asString()).isEqualTo(order.number());
              assertThat(payback.required("way").asString()).isEqualTo("UPI");
              assertThat(payback.required("upiId").asString()).isEqualTo(UPI_ID);
              assertThat(payback.required("accountNumber").isNull()).isTrue();
              assertThat(payback.required("reference").asString()).isEqualTo(UPI_REFERENCE);
              assertThat(payback.required("amount").asString()).endsWith(" rupees");
            });
    assertThat(his.required("cashPaybacks")).isEmpty();
    assertThat(his.toString()).doesNotContain(UPI_ID, UPI_REFERENCE);
    assertThat(mine.required("explained").valueStream().map(part -> part.required("part").asString()))
        .contains("cashPaybacks");
  }

  /**
   * P11: the admin's answer offers the payback only while the cash is owed, and once it is recorded shows it, with one
   * more query for an order in cash whose payment is REFUNDED. An order paid online never offers it.
   */
  @Test
  void theAdminsAnswerFollowsThePayback() {
    Placed order = paying.owed(shopper);
    Placed online = paying.accepting.askedAndPaid(shopper).order();
    Accepting.assertAccepted(paying.accepting.allBack(online, UUID.randomUUID()), online);
    paying.factsOf(online);
    JsonNode owed = paying.adminRead(order);
    assertThat(owed.required("mayRecordPayback").asBoolean()).isTrue();
    assertThat(owed.required("cashPayback").isNull()).isTrue();
    assertThat(owed.required("allowedMoves")).isEmpty();
    assertThat(paying.adminRead(online).required("mayRecordPayback").asBoolean()).isFalse();
    long queriesOwed = statements.causedBy(() -> paying.adminRead(order), "orders");
    long elsewhereOwed = statements.causedBy(() -> paying.adminRead(order), ANY_OTHER);

    assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);
    // Its listeners and the audit entry first, so that only the admin's read is counted.
    paying.factsOf(order);
    paying.auditOf(order);

    JsonNode paid = paying.adminRead(order);
    assertThat(paid.required("paymentStatus").asString()).isEqualTo("REFUNDED");
    assertThat(paid.required("mayRecordPayback").asBoolean()).isFalse();
    JsonNode payback = paid.required("cashPayback");
    assertThat(payback.propertyNames())
        .containsExactly(
            "amountPaise",
            "way",
            "upiId",
            "accountNumber",
            "ifsc",
            "reference",
            "paidBackBy",
            "paidBackAt",
            "forgottenAt");
    assertThat(payback.required("amountPaise").asLong()).isEqualTo(paying.totalOf(order));
    assertThat(payback.required("way").asString()).isEqualTo("UPI");
    assertThat(payback.required("upiId").asString()).isEqualTo(UPI_ID);
    assertThat(payback.required("accountNumber").isNull()).isTrue();
    assertThat(payback.required("ifsc").isNull()).isTrue();
    assertThat(payback.required("reference").asString()).isEqualTo(UPI_REFERENCE);
    assertThat(payback.required("paidBackBy").asString()).isEqualTo(admin.id().toString());
    assertThat(payback.required("forgottenAt").isNull()).isTrue();
    assertThat(paid.required("cashCollection").isObject()).as("who recorded the cash stays shown").isTrue();
    assertThat(statements.causedBy(() -> paying.adminRead(order), "orders"))
        .as("one more, for the payback")
        .isEqualTo(queriesOwed + 1);
    assertThat(statements.causedBy(() -> paying.adminRead(order), ANY_OTHER))
        .as("the parcel from shipping, as before")
        .isEqualTo(elsewhereOwed);
    assertThat(paying.adminRead(online).required("cashPayback").isNull()).isTrue();
  }

  /** P12: the shopper's own order is refunded, and shows nothing of where the money went. */
  @Test
  void theShopperSeesTheOrderRefunded() {
    Placed order = paying.owed(shopper);

    assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);

    JsonNode read = Cancelling.read(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("RETURNED");
    assertThat(read.required("paymentStatus").asString()).isEqualTo("REFUNDED");
    assertThat(read.toString()).doesNotContain(UPI_ID, UPI_REFERENCE);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private String emailOf(Shopper who) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }

  /** The shopper deletes the account, from a browser that signed in a moment ago. */
  private static Answer delete(Browser browser) {
    var form = new HashMap<String, Object>();
    form.put("currentPassword", null);
    return browser.post(DELETION, form);
  }

  private static JsonNode export(Browser browser) {
    Answer answer = browser.post("/api/v1/me/data-export", Map.of());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
