package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Accepting.assertAccepted;
import static com.polluxkart.order.internal.Paying.assertRefused;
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
import com.polluxkart.order.internal.Accepting.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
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
 * An admin accepts the return of a delivered order (#401), over the address of the admin's page of the order, with
 * orders placed through the checkout, shipped with a real invoice and a consumed reservation, delivered and asked to
 * return. What follows the move, the credit note, the units, the refund and the email, runs after it, so every check of
 * it waits for the listeners. The ids are those of docs/design/test/issue-401-accept-returns.md.
 */
@IntegrationTest
class ReturnAcceptTest {

  private static final List<String> ASKED_ONLINE =
      List.of(
          "- PENDING_PAYMENT SHOPPER",
          "PENDING_PAYMENT CONFIRMED SYSTEM",
          "CONFIRMED PACKED ADMIN",
          "PACKED SHIPPED ADMIN",
          "SHIPPED DELIVERED ADMIN",
          "DELIVERED RETURN_REQUESTED ADMIN");

  private static final List<String> ASKED_IN_CASH =
      List.of(
          "- CONFIRMED SHOPPER",
          "CONFIRMED PACKED ADMIN",
          "PACKED SHIPPED ADMIN",
          "SHIPPED DELIVERED ADMIN",
          "DELIVERED RETURN_REQUESTED ADMIN");

  private static final String NOTE = "The screen of one phone is cracked, as the shopper said.";

  private static final String CASH_BACK =
      " in cash on delivery. We pay it back to a UPI ID or bank account of yours within 7 working days, and we will get"
          + " in touch to ask which one.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    accepting = new Accepting(shop, people, port);
    cancelling = accepting.cancelling;
    shopper = cancelling.shopper();
    admin = accepting.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    accepting.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * A1: a delivered order paid online, asked to return, is accepted with every unit back: one move by the admin with
   * its audit entry, one credit note, the unit back on sale once, the whole total refunded once, and one email that
   * names it. The parcel stays delivered.
   */
  @Test
  void anOrderPaidOnlineIsReturnedAndAllOfItsMoneyGoesBack() {
    Paid paid = accepting.askedAndPaid(shopper);
    Placed order = paid.order();
    long total = accepting.totalOf(order);
    String sku = cancelling.sku();
    int onHand = accepting.onHand(sku);

    JsonNode accepted = assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);

    Instant at = Instant.parse(accepted.required("returnedAt").asString());
    assertThat(accepting.factsOf(order))
        .isEqualTo(
            new Facts(
                "RETURNED",
                "REFUNDED",
                append(ASKED_ONLINE, "RETURN_REQUESTED RETURNED ADMIN"),
                List.of("DELIVERED true false"),
                List.of("RETURNED"),
                "RETURNED",
                List.of(sku + " 1"),
                List.of(total + " PROCESSED RETURNED"),
                1,
                List.of("1 1")));
    assertThat(accepting.onHand(sku)).as("its unit is on sale again").isEqualTo(onHand + 1);
    Map<String, Object> row =
        database.queryForMap(
            "SELECT id, actor_id, note, at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RETURNED'",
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
    assertThat(cancelling.refundKeysOf(order)).containsExactly(ReturnedOrders.keyOf(order.id(), paid.attempt()));
    OutgoingEmail email = accepting.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("We have accepted the return of order " + order.number());
    assertThat(email.text())
        .startsWith(
            "Your order "
                + order.number()
                + " is back with us, and we have accepted its return.\n\n"
                + "We have started the refund of ₹29,999, the whole amount, back to the account or card that you paid"
                + " with.")
        .contains("/account/orders/" + order.number())
        .doesNotContain("cash", "UPI");
  }

  /**
   * A2: a delivered order in cash whose cash was recorded is accepted: its cash is owed at once, in the move's
   * transaction, before any listener runs. The credit note and the unit as for one paid online, no refund through
   * Razorpay, and the email names the total in cash and how it comes back.
   */
  @Test
  void anOrderInCashWithItsCashRecordedIsReturnedAndOwesItsCash() {
    Placed order = accepting.askedInCashCollected(shopper);
    long total = accepting.totalOf(order);
    String sku = cancelling.sku();
    int onHand = accepting.onHand(sku);
    assertThat(accepting.adminRead(order).required("refundIfReturnedPaise").asLong()).isEqualTo(total);

    assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);

    assertThat(paymentOf(order)).as("owed with the move, not by a listener").isEqualTo("REFUND_PENDING");
    assertThat(accepting.factsOf(order))
        .isEqualTo(
            new Facts(
                "RETURNED",
                "REFUND_PENDING",
                append(ASKED_IN_CASH, "RETURN_REQUESTED RETURNED ADMIN"),
                List.of("DELIVERED true false"),
                List.of("RETURNED"),
                "RETURNED",
                List.of(sku + " 1"),
                List.of(),
                1,
                List.of("1 1")));
    assertThat(accepting.onHand(sku)).isEqualTo(onHand + 1);
    JsonNode read = accepting.adminRead(order);
    assertThat(read.required("paymentStatus").asString()).isEqualTo("REFUND_PENDING");
    assertThat(read.required("mayRecordCash").asBoolean()).isFalse();
    assertThat(read.required("cashCollection").isObject()).as("who recorded the cash stays shown").isTrue();
    OutgoingEmail email = accepting.emailOf(order);
    assertThat(email.text())
        .startsWith("Your order " + order.number() + " is back with us, and we have accepted its return.\n\nYou paid ₹")
        .contains(CASH_BACK)
        .doesNotContain("refund of", "account or card");
  }

  /**
   * A3: a delivered order in cash whose cash nobody recorded is not accepted, and nothing changes. The page is offered
   * "Record the cash" and no accept. Once the cash is recorded, the same key is accepted.
   */
  @Test
  void anOrderInCashWhoseCashIsNotRecordedWaitsForIt() {
    Placed order = accepting.askedInCash(shopper);
    Facts before = accepting.factsOf(order);
    JsonNode waiting = accepting.adminRead(order);
    assertThat(accepting.movesOf(order)).containsExactly("DELIVERED");
    assertThat(waiting.required("refundIfReturnedPaise").isNull()).isTrue();
    assertThat(waiting.required("mayRecordCash").asBoolean()).isTrue();
    UUID key = UUID.randomUUID();

    assertRefused(accepting.allBack(order, key), 409, "cash_not_recorded");

    assertThat(accepting.factsOf(order)).isEqualTo(before);
    assertThat(before.payment()).isEqualTo("COD_PENDING");
    assertThat(before.checked()).isEmpty();
    assertThat(cancelling.published("order.credit_returned_order", order)).as("no event").isZero();
    Delivering.assertCollected(accepting.delivering.recordCash(order, UUID.randomUUID()), order);
    assertThat(accepting.movesOf(order)).containsExactly("RETURNED", "REPLACEMENT_DUE", "DELIVERED");

    assertAccepted(accepting.allBack(order, key), order);

    Facts after = accepting.factsOf(order);
    assertThat(after.status()).isEqualTo("RETURNED");
    assertThat(after.payment()).isEqualTo("REFUND_PENDING");
    assertThat(after.emails()).isOne();
  }

  /**
   * A4: an order of two lines is accepted with one unit of the second line written off: one movement for each line
   * with a unit back, and the record and the history say what was written off and why. The shopper never sees the
   * note.
   */
  @Test
  void aUnitThatFailsTheCheckIsWrittenOffAndNeverGoesBackOnSale() {
    Paid paid = accepting.askedWithTwoLines(shopper);
    Placed order = paid.order();
    long total = accepting.totalOf(order);
    assertThat(accepting.quantitiesOf(order)).containsExactly(1, 2);
    assertThat(accepting.skusOf(order)).containsExactly(cancelling.blue(), cancelling.sku());
    int blue = accepting.onHand(cancelling.blue());
    int black = accepting.onHand(cancelling.sku());

    assertAccepted(accepting.accept(order, List.of(1, 1), "  " + NOTE + " ", UUID.randomUUID()), order);

    Facts facts = accepting.factsOf(order);
    // In the order in which the stock rows are locked, which is not the order of the lines.
    assertThat(facts.unitsBack()).containsExactlyInAnyOrder(cancelling.blue() + " 1", cancelling.sku() + " 1");
    assertThat(facts.checked()).containsExactly("1 1", "2 1");
    assertThat(facts.refunds()).as("the whole total, whatever came back").containsExactly(total + " PROCESSED RETURNED");
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(accepting.onHand(cancelling.blue())).isEqualTo(blue + 1);
    assertThat(accepting.onHand(cancelling.sku())).as("one of two is written off").isEqualTo(black + 1);
    assertThat(
            database.queryForObject(
                "SELECT note FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RETURNED'",
                String.class,
                order.id().value()))
        .isEqualTo(NOTE);
    JsonNode read = accepting.adminRead(order);
    assertThat(read.required("returned").valueStream().map(line -> line.required("unitsBack").asInt()))
        .containsExactly(1, 1);
    assertThat(read.required("returned").valueStream().map(line -> line.required("unitsWrittenOff").asInt()))
        .containsExactly(0, 1);
    assertThat(read.required("sentBack").isNull()).isTrue();
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("note").asString()).isEqualTo(NOTE);
    assertThat(Cancelling.read(shopper, order).toString()).as("the shopper never sees the note").doesNotContain("cracked");
    assertThat(accepting.emailOf(order).text()).doesNotContain("cracked");
  }

  /** A5: every unit written off: the reservation comes back, no unit goes back on sale, and the money goes back. */
  @Test
  void anOrderWhoseUnitsAllFailTheCheckPutsNothingBackOnSale() {
    Placed order = accepting.askedAndPaid(shopper).order();
    int onHand = accepting.onHand(cancelling.sku());

    assertAccepted(accepting.accept(order, List.of(0), NOTE, UUID.randomUUID()), order);

    Facts facts = accepting.factsOf(order);
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.unitsBack()).as("no movement").isEmpty();
    assertThat(facts.checked()).containsExactly("1 0");
    assertThat(facts.creditNotes()).containsExactly("RETURNED");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand);
  }

  /**
   * A6: an admin accepts a return only from RETURN_REQUESTED, and the table says so before anything of the order is
   * read. A number that no order has is refused the same.
   */
  @Test
  void aReturnIsAcceptedOnlyWhileItIsAskedFor() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts asked = accepting.factsOf(order);

    for (String from :
        List.of("PENDING_PAYMENT", "CONFIRMED", "PACKED", "SHIPPED", "DELIVERED", "RTO", "RETURNED", "CANCELLED")) {
      assertThat(
              statements.causedBy(
                  () ->
                      assertRefused(
                          Accepting.accept(admin, order.number(), from, List.of(1), null, key()),
                          409,
                          "illegal_transition"),
                  "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    assertRefused(Accepting.accept(admin, "PK0001-99999", "DELIVERED", List.of(1), null, key()), 409, "illegal_transition");
    assertThat(accepting.factsOf(order)).isEqualTo(asked);
  }

  /** A7: a return that was declined since the page showed it is not accepted. */
  @Test
  void aDeclinedReturnIsNeverAccepted() {
    Placed order = accepting.askedAndPaid(shopper).order();
    Returning.assertDeclined(accepting.returning.decline(order, "The seal is broken.", UUID.randomUUID()), order);
    Facts declined = accepting.factsOf(order);

    assertRefused(accepting.allBack(order, UUID.randomUUID()), 409, "order_status_changed");

    assertThat(accepting.factsOf(order)).isEqualTo(declined);
    assertThat(declined.status()).isEqualTo("DELIVERED");
  }

  /** A8: a body without its status or its units, an unknown status, a long note, or no key is a field error. */
  @Test
  void aRequestWithoutItsFieldsOrItsKeyChangesNothing() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts before = accepting.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/return-accept";
    Browser browser = admin.browser();

    List<Answer> answers =
        List.of(
            Accepting.accept(admin, order.number(), null, List.of(1), null, key()),
            Accepting.accept(admin, order.number(), "RETURN_REQUESTED", null, null, key()),
            Accepting.accept(admin, order.number(), "CHECKED", List.of(1), null, key()),
            Accepting.accept(admin, order.number(), "RETURN_REQUESTED", List.of(), null, key()),
            Accepting.accept(admin, order.number(), "RETURN_REQUESTED", List.of(0), "x".repeat(501), key()),
            browser.post(path, Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1))),
            browser.postOnce(path, "not-a-key", Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1))));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(answers.getFirst().body()).contains("from");
    assertThat(accepting.factsOf(order)).isEqualTo(before);
  }

  /** A9: units back that do not fit the order, and a unit written off without a note. */
  @Test
  void unitsBackThatDoNotFitTheOrderChangeNothing() {
    Placed order = accepting.askedWithTwoLines(shopper).order();
    Facts before = accepting.factsOf(order);

    assertRefused(accepting.accept(order, List.of(1), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(accepting.accept(order, List.of(1, 2, 0), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(accepting.accept(order, List.of(2, 2), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(accepting.accept(order, List.of(1, -1), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(accepting.accept(order, Arrays.asList(1, null), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(accepting.accept(order, List.of(1, 1), null, UUID.randomUUID()), 400, "write_off_note_needed");
    assertRefused(accepting.accept(order, List.of(0, 2), " \n ", UUID.randomUUID()), 400, "write_off_note_needed");

    assertThat(accepting.factsOf(order)).isEqualTo(before);
  }

  /** A10: a number that no order has. */
  @Test
  void anOrderThatDoesNotExistIsNotFound() {
    assertRefused(
        Accepting.accept(admin, "PK0001-99999", "RETURN_REQUESTED", List.of(1), null, key()), 404, "order_not_found");
  }

  /** A11: only an admin who entered the code accepts a return. */
  @Test
  void onlyAnAdminWithTheCodeAcceptsAReturn() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts before = accepting.factsOf(order);
    String key = key();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Accepting.accept(who, order.number(), "RETURN_REQUESTED", List.of(1), null, key).status())
          .isEqualTo(403);
    }
    assertThat(
            new Browser(port)
                .postOnce(
                    "/api/v1/admin/orders/" + order.number() + "/return-accept",
                    key,
                    Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1)))
                .status())
        .isEqualTo(401);
    assertThat(accepting.factsOf(order)).isEqualTo(before);
  }

  /**
   * A12: the same press again gets the first answer and changes nothing. The same key with other units, another note,
   * or the key that asked for the return is refused.
   */
  @Test
  void aReturnAcceptedTwiceGetsItsFirstAnswer() {
    Placed order = accepting.delivering.deliveredInCash(shopper);
    UUID asking = UUID.randomUUID();
    Returning.assertAsked(accepting.returning.ask(order, Accepting.REASON, null, asking), order);
    Delivering.assertCollected(accepting.delivering.recordCash(order, UUID.randomUUID()), order);
    UUID key = UUID.randomUUID();
    Answer first = accepting.accept(order, List.of(1), NOTE, key);
    assertAccepted(first, order);
    Facts accepted = accepting.factsOf(order);

    Answer again = accepting.accept(order, List.of(1), NOTE, key);

    assertAccepted(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(accepting.factsOf(order)).isEqualTo(accepted);
    assertThat(accepted.emails()).isOne();
    assertRefused(accepting.accept(order, List.of(0), NOTE, key), 400, "move_key_reused");
    assertRefused(accepting.accept(order, List.of(1), "Another note.", key), 400, "move_key_reused");
    assertRefused(accepting.accept(order, List.of(1), null, key), 400, "move_key_reused");
    assertRefused(accepting.accept(order, List.of(1), NOTE, asking), 400, "move_key_reused");
    assertThat(accepting.factsOf(order)).isEqualTo(accepted);
    assertThat(cancelling.published("order.restock_returned_order", order)).isOne();
    assertThat(cancelling.published("order.order_returned_email", order)).isOne();
  }

  /**
   * A13: the admin's answer offers the accept while the return waits, with what it would give back, online and in cash,
   * and nothing once it is accepted.
   */
  @Test
  void theAdminsAnswerFollowsTheReturn() {
    Placed online = accepting.askedAndPaid(shopper).order();
    Placed cash = accepting.askedInCashCollected(shopper);
    for (Placed order : List.of(online, cash)) {
      JsonNode asked = accepting.adminRead(order);
      assertThat(accepting.movesOf(order)).containsExactly("RETURNED", "REPLACEMENT_DUE", "DELIVERED");
      assertThat(asked.required("refundIfReturnedPaise").asLong()).isEqualTo(accepting.totalOf(order));
      assertThat(asked.required("refundIfCancelledPaise").isNull()).isTrue();
      assertThat(asked.required("refundIfSentBackPaise").isNull()).isTrue();
      assertThat(asked.required("returned").isNull()).isTrue();
      assertThat(asked.required("creditNoteNumber").isNull()).isTrue();
      assertThat(asked.required("returnAsked").required("reason").asString()).isEqualTo(Accepting.REASON);

      assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);
      accepting.factsOf(order);

      JsonNode back = accepting.adminRead(order);
      assertThat(back.required("allowedMoves")).isEmpty();
      assertThat(back.required("refundIfReturnedPaise").isNull()).isTrue();
      assertThat(back.required("returnAsked").isNull()).isTrue();
      assertThat(back.required("returned")).hasSize(1);
      assertThat(back.required("returned").get(0).required("unitsBack").asInt()).isOne();
      assertThat(back.required("returned").get(0).required("unitsWrittenOff").asInt()).isZero();
      assertThat(back.required("creditNoteNumber").asString()).matches("CN/\\d{2}-\\d{2}/\\d{6}");
      assertThat(back.required("invoiceNumber").asString()).isNotEqualTo(back.required("creditNoteNumber").asString());
    }
    assertThat(accepting.adminRead(online).required("paymentStatus").asString()).isEqualTo("REFUNDED");
    assertThat(accepting.adminRead(cash).required("paymentStatus").asString()).isEqualTo("REFUND_PENDING");
  }

  /** A14: the shopper's own order was returned, with the move in its history and its credit note. */
  @Test
  void theShopperSeesTheOrderReturned() {
    Placed order = accepting.askedInCashCollected(shopper);

    JsonNode accepted = assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);
    accepting.factsOf(order);

    JsonNode read = Cancelling.read(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("RETURNED");
    assertThat(read.required("paymentStatus").asString()).isEqualTo("REFUND_PENDING");
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("to").asString()).isEqualTo("RETURNED");
    assertThat(last.has("note")).isFalse();
    assertThat(Instant.parse(last.required("at").asString()))
        .isEqualTo(Instant.parse(accepted.required("returnedAt").asString()));
    assertThat(read.required("creditNoteNumber").asString()).startsWith("CN/");
  }

  /**
   * A15: an order that two tabs paid is returned: the second payment went back by itself (#144), so the answer and the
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
    Shipping shipping = accepting.delivering.shipping;
    Shipping.assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    Shipping.assertShipped(
        shipping.ship(order, accepting.delivering.courier, "AWB-" + order.number(), UUID.randomUUID()), order);
    Delivering.assertDelivered(accepting.delivering.deliver(order, UUID.randomUUID()), order);
    accepting.ask(order);
    long total = accepting.totalOf(order);
    accepting.factsOf(order);
    assertThat(accepting.adminRead(order).required("refundIfReturnedPaise").asLong()).isEqualTo(total);

    assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);

    Facts facts = accepting.factsOf(order);
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.refunds()).containsExactly(total + " PROCESSED PAID_TWICE", total + " PROCESSED RETURNED");
    assertThat(RazorpayStandIn.refunds(one.payment())).hasSize(1);
    assertThat(RazorpayStandIn.refunds(two.payment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order))
        .containsExactly(
            LatePayments.refundKeyOf(cancelling.attemptOf(order, 2)),
            ReturnedOrders.keyOf(order.id(), cancelling.attemptOf(order, 1)));
    assertThat(accepting.emailOf(order).text()).contains("We have started the refund of ₹29,999, the whole amount,");
  }

  /**
   * A16: what came back is read in the order of the lines, also when its numbers sort the other way: the first line all
   * written off, the second all back. The admin's answer names each line's own, and the same press again finds the
   * units that it asked for.
   */
  @Test
  void whatCameBackStaysInTheOrderOfTheLines() {
    Placed order = accepting.askedWithTwoLines(shopper).order();
    assertThat(accepting.quantitiesOf(order)).containsExactly(1, 2);
    UUID key = UUID.randomUUID();
    Answer first = accepting.accept(order, List.of(0, 2), NOTE, key);
    assertAccepted(first, order);

    JsonNode read = accepting.adminRead(order);
    assertThat(read.required("returned").valueStream().map(line -> line.required("unitsBack").asInt()))
        .containsExactly(0, 2);
    assertThat(read.required("returned").valueStream().map(line -> line.required("unitsWrittenOff").asInt()))
        .containsExactly(1, 0);
    Answer again = accepting.accept(order, List.of(0, 2), NOTE, key);
    assertAccepted(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertRefused(accepting.accept(order, List.of(1, 0), NOTE, key), 400, "move_key_reused");
  }

  /**
   * A17: a return declined, asked for again within its window, and accepted: one record of the check, one credit note,
   * one refund and one email of the accept, beside the two emails of the requests and the one of the decline.
   */
  @Test
  void aReturnAskedForAgainAfterADeclineIsAccepted() {
    Placed order = accepting.askedAndPaid(shopper).order();
    Returning.assertDeclined(accepting.returning.decline(order, "The seal is broken.", UUID.randomUUID()), order);
    accepting.ask(order);

    assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);

    Facts facts = accepting.factsOf(order);
    assertThat(facts.status()).isEqualTo("RETURNED");
    assertThat(facts.checked()).containsExactly("1 1");
    assertThat(facts.creditNotes()).containsExactly("RETURNED");
    assertThat(facts.refunds()).hasSize(1);
    assertThat(facts.emails()).isOne();
    Returning.Facts returns = accepting.returning.factsOf(order);
    assertThat(returns.askedEmails()).isEqualTo(2);
    assertThat(returns.declinedEmails()).isOne();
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
}
