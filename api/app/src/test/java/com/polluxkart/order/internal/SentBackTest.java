package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.SendingBack.assertSentBack;
import static com.polluxkart.order.internal.Shipping.append;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.order.internal.SendingBack.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * An admin records that the courier brought a shipped order back to the shop undelivered (#152), over the address of
 * the admin's page of the order, with orders placed through the checkout and shipped with a real invoice, a real parcel
 * and a consumed reservation. What follows the move, the parcel, the credit note, the units, the refund and the email,
 * runs after it, so every check of it waits for the listeners. The ids are those of
 * docs/design/test/issue-152-returned-to-origin.md.
 */
@IntegrationTest
class SentBackTest {

  private static final List<String> SHIPPED_ONLINE =
      List.of(
          "- PENDING_PAYMENT SHOPPER",
          "PENDING_PAYMENT CONFIRMED SYSTEM",
          "CONFIRMED PACKED ADMIN",
          "PACKED SHIPPED ADMIN");

  private static final List<String> SHIPPED_IN_CASH =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN");

  private static final String NOTE = "The box of one phone was crushed.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private SendingBack sendingBack;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    sendingBack = new SendingBack(shop, people, port);
    cancelling = sendingBack.cancelling;
    shopper = cancelling.shopper();
    admin = sendingBack.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    sendingBack.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * S1: a shipped order paid online comes back with every unit: one move by the admin with its audit entry, its parcel
   * come back at the move's moment, one credit note, the unit back on sale once, the whole total refunded once, and
   * one email that names it.
   */
  @Test
  void aShippedOrderPaidOnlineComesBackAndAllOfItsMoneyGoesBack() {
    Paid paid = sendingBack.shippedAndPaid(shopper);
    Placed order = paid.order();
    long total = totalOf(order);
    String sku = cancelling.sku();
    int onHand = sendingBack.onHand(sku);

    JsonNode back = assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order);

    Instant at = Instant.parse(back.required("sentBackAt").asString());
    assertThat(sendingBack.factsOf(order))
        .isEqualTo(
            new Facts(
                "RTO",
                "REFUNDED",
                append(SHIPPED_ONLINE, "SHIPPED RTO ADMIN"),
                List.of("SENT_BACK false true"),
                List.of("SENT_BACK"),
                "SENT_BACK",
                List.of(sku + " 1"),
                List.of(total + " PROCESSED SENT_BACK"),
                1,
                List.of("1 1")));
    assertThat(sendingBack.onHand(sku)).as("its unit is on sale again").isEqualTo(onHand + 1);
    assertThat(parcelSentBackAt(order)).isEqualTo(at);
    Map<String, Object> row =
        database.queryForMap(
            "SELECT id, actor_id, note, at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RTO'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("note")).isNull();
    assertThat(((Timestamp) row.get("at")).toInstant()).isEqualTo(at);
    UUID move = (UUID) row.get("id");
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> database.queryForObject("SELECT count(*) = 1 FROM audit.audit_log WHERE id = ?", Boolean.class, move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment()))
        .singleElement()
        .satisfies(made -> assertThat(made.path("amount").asLong()).isEqualTo(total));
    assertThat(cancelling.refundKeysOf(order)).containsExactly(SentBackOrders.keyOf(order.id(), paid.attempt()));
    OutgoingEmail email = sendingBack.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " came back to us");
    assertThat(email.text())
        .startsWith(
            "The courier could not deliver your order "
                + order.number()
                + ", and brought it back to us.\n\nWe have started the refund of ₹29,999, the whole amount,")
        .contains("If you still want it, please place a new order.", "/account/orders/" + order.number())
        .doesNotContain("nothing to pay");
    JsonNode read = sendingBack.adminRead(order);
    assertThat(read.required("status").asString()).isEqualTo("RTO");
    assertThat(read.required("allowedMoves")).isEmpty();
    assertThat(read.required("refundIfSentBackPaise").isNull()).isTrue();
    assertThat(read.required("sentBack")).hasSize(1);
    assertThat(read.required("sentBack").get(0).required("unitsBack").asInt()).isOne();
    assertThat(read.required("sentBack").get(0).required("unitsWrittenOff").asInt()).isZero();
    assertThat(read.required("creditNoteNumber").asString()).startsWith("CN/");
  }

  /**
   * S2: a shipped order in cash comes back: the parcel, the credit note and the unit as for one paid online, and no
   * refund. Its cash can never be recorded, and it no longer counts among its shopper's open orders in cash.
   */
  @Test
  void aShippedOrderInCashComesBackWithNothingToRefund() {
    Placed order = sendingBack.shippedInCash(shopper);
    String sku = cancelling.sku();
    int onHand = sendingBack.onHand(sku);
    int open = openCashOrdersOf(shopper);
    assertThat(sendingBack.adminRead(order).required("refundIfSentBackPaise").asLong()).as("cash").isZero();

    assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order);

    assertThat(sendingBack.factsOf(order))
        .isEqualTo(
            new Facts(
                "RTO",
                "COD_PENDING",
                append(SHIPPED_IN_CASH, "SHIPPED RTO ADMIN"),
                List.of("SENT_BACK false true"),
                List.of("SENT_BACK"),
                "SENT_BACK",
                List.of(sku + " 1"),
                List.of(),
                1,
                List.of("1 1")));
    assertThat(sendingBack.onHand(sku)).isEqualTo(onHand + 1);
    assertThat(openCashOrdersOf(shopper)).as("it is open no more").isEqualTo(open - 1);
    assertRefused(sendingBack.delivering.recordCash(order, UUID.randomUUID()), 409, "order_not_delivered");
    assertThat(sendingBack.adminRead(order).required("mayRecordCash").asBoolean()).isFalse();
    OutgoingEmail email = sendingBack.emailOf(order);
    assertThat(email.text())
        .startsWith(
            "The courier could not deliver your order "
                + order.number()
                + ", and brought it back to us.\n\nIt was to be paid in cash on delivery, so there is nothing to pay.")
        .doesNotContain("refund");
  }

  /**
   * S3: an order of two lines comes back with one unit of the second line written off: one movement for each line with
   * a unit back, and the record and the history say what was written off and why.
   */
  @Test
  void aUnitThatFailsTheCheckIsWrittenOffAndNeverGoesBackOnSale() {
    Paid paid = sendingBack.shippedWithTwoLines(shopper);
    Placed order = paid.order();
    long total = totalOf(order);
    List<String> skus = sendingBack.skusOf(order);
    assertThat(sendingBack.quantitiesOf(order)).containsExactly(1, 2);
    assertThat(skus).containsExactly(cancelling.blue(), cancelling.sku());
    int blue = sendingBack.onHand(cancelling.blue());
    int black = sendingBack.onHand(cancelling.sku());

    assertSentBack(sendingBack.sendBack(order, List.of(1, 1), "  " + NOTE + " ", UUID.randomUUID()), order);

    Facts facts = sendingBack.factsOf(order);
    // In the order in which the stock rows are locked, which is not the order of the lines.
    assertThat(facts.unitsBack()).containsExactlyInAnyOrder(cancelling.blue() + " 1", cancelling.sku() + " 1");
    assertThat(facts.checked()).containsExactly("1 1", "2 1");
    assertThat(facts.refunds()).as("the whole total, whatever came back").containsExactly(total + " PROCESSED SENT_BACK");
    assertThat(facts.stock()).isEqualTo("SENT_BACK");
    assertThat(sendingBack.onHand(cancelling.blue())).isEqualTo(blue + 1);
    assertThat(sendingBack.onHand(cancelling.sku())).as("one of two is written off").isEqualTo(black + 1);
    assertThat(
            database.queryForObject(
                "SELECT note FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RTO'",
                String.class,
                order.id().value()))
        .isEqualTo(NOTE);
    JsonNode read = sendingBack.adminRead(order);
    assertThat(read.required("sentBack").valueStream().map(line -> line.required("unitsBack").asInt()))
        .containsExactly(1, 1);
    assertThat(read.required("sentBack").valueStream().map(line -> line.required("unitsWrittenOff").asInt()))
        .containsExactly(0, 1);
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("note").asString()).isEqualTo(NOTE);
    JsonNode shoppers = Cancelling.read(shopper, order);
    assertThat(shoppers.toString()).as("the shopper never sees the note").doesNotContain("crushed");
  }

  /**
   * S15: what came back is read in the order of the lines, also when its numbers sort the other way: the first line
   * all back, the second all written off. The admin's answer names each line's own, and the same press again finds the
   * units that it asked for.
   */
  @Test
  void whatCameBackStaysInTheOrderOfTheLines() {
    Placed order = sendingBack.shippedWithTwoLines(shopper).order();
    assertThat(sendingBack.quantitiesOf(order)).containsExactly(1, 2);
    UUID key = UUID.randomUUID();
    Answer first = sendingBack.sendBack(order, List.of(1, 0), NOTE, key);
    assertSentBack(first, order);

    JsonNode read = sendingBack.adminRead(order);
    assertThat(read.required("sentBack").valueStream().map(line -> line.required("unitsBack").asInt()))
        .containsExactly(1, 0);
    assertThat(read.required("sentBack").valueStream().map(line -> line.required("unitsWrittenOff").asInt()))
        .containsExactly(0, 2);
    Answer again = sendingBack.sendBack(order, List.of(1, 0), NOTE, key);
    assertSentBack(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertRefused(sendingBack.sendBack(order, List.of(0, 1), NOTE, key), 400, "move_key_reused");
  }

  /** S4: every unit written off: the reservation comes back, and no unit goes back on sale. */
  @Test
  void anOrderWhoseUnitsAllFailTheCheckPutsNothingBackOnSale() {
    Placed order = sendingBack.shippedAndPaid(shopper).order();
    int onHand = sendingBack.onHand(cancelling.sku());

    assertSentBack(sendingBack.sendBack(order, List.of(0), NOTE, UUID.randomUUID()), order);

    Facts facts = sendingBack.factsOf(order);
    assertThat(facts.stock()).isEqualTo("SENT_BACK");
    assertThat(facts.unitsBack()).as("no movement").isEmpty();
    assertThat(facts.checked()).containsExactly("1 0");
    assertThat(facts.creditNotes()).containsExactly("SENT_BACK");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(sendingBack.onHand(cancelling.sku())).isEqualTo(onHand);
  }

  /**
   * S5: an admin records a parcel back only from SHIPPED, and the table says so before anything of the order is read.
   * A number that no order has is refused the same.
   */
  @Test
  void anOrderComesBackOnlyFromShipped() {
    Placed order = sendingBack.shippedInCash(shopper);
    Facts shipped = sendingBack.factsOf(order);

    for (String from :
        List.of(
            "PENDING_PAYMENT", "CONFIRMED", "PACKED", "DELIVERED", "RTO", "RETURN_REQUESTED", "RETURNED", "CANCELLED")) {
      assertThat(
              statements.causedBy(
                  () ->
                      assertRefused(
                          SendingBack.sendBack(admin, order.number(), from, List.of(1), null, key()),
                          409,
                          "illegal_transition"),
                  "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    assertRefused(SendingBack.sendBack(admin, "PK0001-99999", "PACKED", List.of(1), null, key()), 409, "illegal_transition");
    assertThat(sendingBack.factsOf(order)).isEqualTo(shipped);
  }

  /** S6: an order that was delivered since the page showed it shipped does not come back. */
  @Test
  void aDeliveredOrderNeverComesBack() {
    Placed order = sendingBack.shippedInCash(shopper);
    assertDelivered(sendingBack.delivering.deliver(order, UUID.randomUUID()), order);
    Facts delivered = sendingBack.factsOf(order);

    assertRefused(sendingBack.allBack(order, UUID.randomUUID()), 409, "order_status_changed");

    assertThat(sendingBack.factsOf(order)).isEqualTo(delivered);
    assertThat(delivered.parcels()).containsExactly("DELIVERED true false");
  }

  /** S7: a body without its status or its units, an unknown status, a long note, or no key is a field error. */
  @Test
  void aRequestWithoutItsFieldsOrItsKeyChangesNothing() {
    Placed order = sendingBack.shippedInCash(shopper);
    Facts before = sendingBack.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/return-to-origin";
    Browser browser = admin.browser();

    List<Answer> answers =
        List.of(
            SendingBack.sendBack(admin, order.number(), null, List.of(1), null, key()),
            SendingBack.sendBack(admin, order.number(), "SHIPPED", null, null, key()),
            SendingBack.sendBack(admin, order.number(), "ARRIVED", List.of(1), null, key()),
            SendingBack.sendBack(admin, order.number(), "SHIPPED", List.of(), null, key()),
            SendingBack.sendBack(admin, order.number(), "SHIPPED", List.of(0), "x".repeat(501), key()),
            browser.post(path, Map.of("from", "SHIPPED", "unitsBack", List.of(1))),
            browser.postOnce(path, "not-a-key", Map.of("from", "SHIPPED", "unitsBack", List.of(1))));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(answers.getFirst().body()).contains("from");
    assertThat(sendingBack.factsOf(order)).isEqualTo(before);
  }

  /** S8: units back that do not fit the order, and a unit written off without a note. */
  @Test
  void unitsBackThatDoNotFitTheOrderChangeNothing() {
    Placed order = sendingBack.shippedWithTwoLines(shopper).order();
    Facts before = sendingBack.factsOf(order);

    assertRefused(sendingBack.sendBack(order, List.of(1), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(sendingBack.sendBack(order, List.of(1, 2, 0), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(sendingBack.sendBack(order, List.of(2, 2), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(sendingBack.sendBack(order, List.of(1, -1), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(sendingBack.sendBack(order, Arrays.asList(1, null), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(sendingBack.sendBack(order, List.of(1, 1), null, UUID.randomUUID()), 400, "write_off_note_needed");
    assertRefused(sendingBack.sendBack(order, List.of(0, 2), " \n ", UUID.randomUUID()), 400, "write_off_note_needed");

    assertThat(sendingBack.factsOf(order)).isEqualTo(before);
  }

  /** S9: a number that no order has. */
  @Test
  void anOrderThatDoesNotExistIsNotFound() {
    assertRefused(SendingBack.sendBack(admin, "PK0001-99999", "SHIPPED", List.of(1), null, key()), 404, "order_not_found");
  }

  /** S10: only an admin who entered the code records a parcel back. */
  @Test
  void onlyAnAdminWithTheCodeRecordsAParcelBack() {
    Placed order = sendingBack.shippedInCash(shopper);
    Facts before = sendingBack.factsOf(order);
    String key = key();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(SendingBack.sendBack(who, order.number(), "SHIPPED", List.of(1), null, key).status()).isEqualTo(403);
    }
    assertThat(
            new Browser(port)
                .postOnce(
                    "/api/v1/admin/orders/" + order.number() + "/return-to-origin",
                    key,
                    Map.of("from", "SHIPPED", "unitsBack", List.of(1)))
                .status())
        .isEqualTo(401);
    assertThat(sendingBack.factsOf(order)).isEqualTo(before);
  }

  /**
   * S11: the same press again gets the first answer and changes nothing. The same key with other units, another note,
   * or the key of another move is refused.
   */
  @Test
  void aParcelRecordedBackTwiceGetsItsFirstAnswer() {
    Placed order = cancelling.inCash(shopper);
    UUID packing = UUID.randomUUID();
    Shipping.assertPacked(sendingBack.shipping.pack(order, "CONFIRMED", packing), order);
    Shipping.assertShipped(
        sendingBack.shipping.ship(order, sendingBack.delivering.courier, "AWB-" + order.number(), UUID.randomUUID()),
        order);
    UUID key = UUID.randomUUID();
    Answer first = sendingBack.sendBack(order, List.of(1), NOTE, key);
    assertSentBack(first, order);
    Facts back = sendingBack.factsOf(order);

    Answer again = sendingBack.sendBack(order, List.of(1), NOTE, key);

    assertSentBack(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(sendingBack.factsOf(order)).isEqualTo(back);
    assertThat(back.emails()).isOne();
    assertRefused(sendingBack.sendBack(order, List.of(0), NOTE, key), 400, "move_key_reused");
    assertRefused(sendingBack.sendBack(order, List.of(1), "Another note.", key), 400, "move_key_reused");
    assertRefused(sendingBack.sendBack(order, List.of(1), null, key), 400, "move_key_reused");
    assertRefused(sendingBack.sendBack(order, List.of(1), NOTE, packing), 400, "move_key_reused");
    assertThat(sendingBack.factsOf(order)).isEqualTo(back);
    assertThat(cancelling.published("order.restock_sent_back_order", order)).isOne();
    assertThat(cancelling.published("order.order_sent_back_email", order)).isOne();
  }

  /**
   * S12: the admin's answer offers the parcel back while the order is shipped, with what it would give back, and
   * nothing once it came back.
   */
  @Test
  void theAdminsAnswerFollowsTheParcelBack() {
    Paid paid = sendingBack.shippedAndPaid(shopper);
    Placed order = paid.order();
    JsonNode shipped = sendingBack.adminRead(order);
    assertThat(sendingBack.movesOf(order)).containsExactly("DELIVERED", "RTO");
    assertThat(shipped.required("refundIfSentBackPaise").asLong()).isEqualTo(totalOf(order));
    assertThat(shipped.required("refundIfCancelledPaise").isNull()).as("no cancel once shipped").isTrue();
    assertThat(shipped.required("sentBack").isNull()).isTrue();
    assertThat(shipped.required("creditNoteNumber").isNull()).isTrue();

    assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order);
    sendingBack.factsOf(order);

    JsonNode back = sendingBack.adminRead(order);
    assertThat(back.required("allowedMoves")).isEmpty();
    assertThat(back.required("refundIfSentBackPaise").isNull()).isTrue();
    assertThat(back.required("sentBack")).hasSize(1);
    assertThat(back.required("creditNoteNumber").asString()).matches("CN/\\d{2}-\\d{2}/\\d{6}");
    assertThat(back.required("invoiceNumber").asString()).isNotEqualTo(back.required("creditNoteNumber").asString());
  }

  /** S13: the shopper's own order came back, with the move in its history, its parcel and its credit note. */
  @Test
  void theShopperSeesTheOrderComeBack() {
    Placed order = sendingBack.shippedInCash(shopper);

    JsonNode back = assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order);
    sendingBack.factsOf(order);

    JsonNode read = Cancelling.read(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("RTO");
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("to").asString()).isEqualTo("RTO");
    assertThat(last.has("note")).isFalse();
    assertThat(Instant.parse(last.required("at").asString()))
        .isEqualTo(Instant.parse(back.required("sentBackAt").asString()));
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo("AWB-" + order.number());
    assertThat(read.required("creditNoteNumber").asString()).startsWith("CN/");
  }

  /**
   * S14: an order that two tabs paid comes back: the second payment went back by itself (#144), so the answer and the
   * email name one total, and the payment that the order kept goes back once.
   */
  @Test
  void anOrderPaidTwiceGetsTheKeptPaymentBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Report one = Paying.paid(first);
    Report two = Paying.paid(second);
    Paying.assertPaid(Paying.check(shopper.person(), order, one));
    Paying.assertRefused(Paying.check(shopper.person(), order, two), 409, "payment_being_checked");
    cancelling.paying.awaitListeners();
    Shipping.assertPacked(sendingBack.shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    Shipping.assertShipped(
        sendingBack.shipping.ship(order, sendingBack.delivering.courier, "AWB-" + order.number(), UUID.randomUUID()),
        order);
    long total = totalOf(order);
    sendingBack.factsOf(order);
    assertThat(sendingBack.adminRead(order).required("refundIfSentBackPaise").asLong()).isEqualTo(total);

    assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order);

    Facts facts = sendingBack.factsOf(order);
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.refunds()).containsExactly(total + " PROCESSED PAID_TWICE", total + " PROCESSED SENT_BACK");
    assertThat(RazorpayStandIn.refunds(one.payment())).hasSize(1);
    assertThat(RazorpayStandIn.refunds(two.payment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order))
        .containsExactly(
            LatePayments.refundKeyOf(cancelling.attemptOf(order, 2)),
            SentBackOrders.keyOf(order.id(), cancelling.attemptOf(order, 1)));
    assertThat(sendingBack.emailOf(order).text()).contains("We have started the refund of ₹29,999, the whole amount,");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private long totalOf(Placed order) {
    return database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }

  private int openCashOrdersOf(Shopper who) {
    return database.queryForObject("SELECT orders.open_cash_orders(?)", Integer.class, who.person().id());
  }

  private Instant parcelSentBackAt(Placed order) {
    return database
        .queryForObject(
            "SELECT sent_back_at FROM shipping.shipments WHERE order_id = ?", Timestamp.class, order.id().value())
        .toInstant();
  }

  private String emailOf(Shopper who) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }
}
