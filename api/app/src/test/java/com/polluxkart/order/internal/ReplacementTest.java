package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Replacing.assertReplaced;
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
import com.polluxkart.order.internal.Replacing.Facts;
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
 * An admin accepts the return of a delivered order with a replacement of the same item (#403), over the address of the
 * admin's page of the order, with orders placed through the checkout, shipped with a real invoice and a consumed
 * reservation, delivered and asked to return. What follows the move, the units held, the units back and the email,
 * runs after it, so every check of it waits for the listeners. The ids are those of
 * docs/design/test/issue-403-replacement.md.
 */
@IntegrationTest
class ReplacementTest {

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

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Replacing replacing;
  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    replacing = new Replacing(shop, people, port);
    accepting = replacing.accepting;
    cancelling = replacing.cancelling;
    shopper = cancelling.shopper();
    admin = replacing.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    replacing.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * P1: a delivered order paid online, asked to return, is accepted with a replacement and every unit back: one move by
   * the admin with its audit entry, the unit that came back on sale once, one more unit held and committed for the
   * replacement, and one email. No refund, no credit note, no second invoice, and the payment stays captured.
   */
  @Test
  void anOrderPaidOnlineGetsAReplacementAndKeepsItsPayment() {
    Paid paid = accepting.askedAndPaid(shopper);
    Placed order = paid.order();
    String sku = cancelling.sku();
    int onHand = accepting.onHand(sku);
    int held = cancelling.held();
    String invoice = replacing.adminRead(order).required("invoiceNumber").asString();

    JsonNode replaced = assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);

    Instant at = Instant.parse(replaced.required("acceptedAt").asString());
    assertThat(replacing.factsOf(order))
        .isEqualTo(
            new Facts(
                "REPLACEMENT_DUE",
                "CAPTURED",
                append(ASKED_ONLINE, "RETURN_REQUESTED REPLACEMENT_DUE ADMIN"),
                List.of("DELIVERED true false"),
                1,
                List.of(),
                "RETURNED",
                List.of("COMMITTED " + sku + " 1"),
                "COMMITTED",
                List.of(sku + " 1"),
                List.of(),
                1,
                0,
                List.of("1 1")));
    assertThat(accepting.onHand(sku)).as("the unit that came back is on hand again").isEqualTo(onHand + 1);
    assertThat(cancelling.held()).as("one more unit is held, for the replacement").isEqualTo(held + 1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
    assertThat(replacing.adminRead(order).required("invoiceNumber").asString()).isEqualTo(invoice);
    Map<String, Object> row =
        database.queryForMap(
            "SELECT id, actor_id, note, at FROM orders.order_status_history"
                + " WHERE order_id = ? AND to_status = 'REPLACEMENT_DUE'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("note")).isNull();
    assertThat(((Timestamp) row.get("at")).toInstant()).isEqualTo(at);
    UUID move = (UUID) row.get("id");
    assertThat(database.queryForObject("SELECT move_id FROM orders.replacements WHERE order_id = ?", UUID.class, order.id().value()))
        .isEqualTo(move);
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> database.queryForObject("SELECT count(*) = 1 FROM audit.audit_log WHERE id = ?", Boolean.class, move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    for (String listener :
        List.of("order.credit_returned_order", "order.refund_returned_order", "order.order_returned_email")) {
      assertThat(cancelling.published(listener, order)).as("no %s", listener).isZero();
    }
    OutgoingEmail email = replacing.emailOf(order);
    assertThat(email.subject()).isEqualTo("We are sending a replacement for order " + order.number());
    assertThat(email.text())
        .startsWith(
            "Your order " + order.number() + " is back with us, and we have accepted its return.\n\n"
                + "As you chose, we are sending you the same item again, at no charge. You keep what you paid, and"
                + " nothing is refunded.")
        .doesNotContain("refund of", "credit note");
  }

  /**
   * P2: an order of two lines with one unit of the second line written off: what came back is recorded line by line
   * with the note, the units that passed go back on sale, and the replacement holds every unit of both lines again.
   */
  @Test
  void aReplacementHoldsEveryUnitWhateverPassedTheCheck() {
    Placed order = accepting.askedWithTwoLines(shopper).order();
    List<String> skus = accepting.skusOf(order);
    int blue = accepting.onHand(skus.get(0));
    int black = accepting.onHand(skus.get(1));

    assertReplaced(replacing.replace(order, List.of(1, 1), NOTE, UUID.randomUUID()), order);

    Facts facts = replacing.factsOf(order);
    assertThat(facts.checked()).containsExactly("1 1", "2 1");
    assertThat(facts.unitsBack()).containsExactlyInAnyOrder(skus.get(0) + " 1", skus.get(1) + " 1");
    assertThat(facts.holding())
        .containsExactlyInAnyOrder("COMMITTED " + skus.get(0) + " 1", "COMMITTED " + skus.get(1) + " 2");
    assertThat(facts.creditNotes()).isEmpty();
    assertThat(facts.refunds()).isEmpty();
    assertThat(accepting.onHand(skus.get(0))).isEqualTo(blue + 1);
    assertThat(accepting.onHand(skus.get(1))).as("the written-off unit stays off").isEqualTo(black + 1);
    assertThat(
            database.queryForObject(
                "SELECT note FROM orders.order_status_history WHERE order_id = ? AND to_status = 'REPLACEMENT_DUE'",
                String.class,
                order.id().value()))
        .isEqualTo(NOTE);
    JsonNode read = replacing.adminRead(order);
    assertThat(read.required("returned").get(1).required("unitsWrittenOff").asInt()).isOne();
    assertThat(Cancelling.read(shopper, order).toString()).as("the shopper never sees the note").doesNotContain("cracked");
    assertThat(replacing.emailOf(order).text()).doesNotContain("cracked");
  }

  /** P3: every unit written off: nothing goes back on sale, and the replacement is held all the same. */
  @Test
  void anOrderWhoseUnitsAllFailTheCheckIsReplacedAllTheSame() {
    Placed order = accepting.askedAndPaid(shopper).order();
    int onHand = accepting.onHand(cancelling.sku());

    assertReplaced(replacing.replace(order, List.of(0), NOTE, UUID.randomUUID()), order);

    Facts facts = replacing.factsOf(order);
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.unitsBack()).as("no movement").isEmpty();
    assertThat(facts.checked()).containsExactly("1 0");
    assertThat(facts.replacement()).isEqualTo("COMMITTED");
    assertThat(facts.payment()).isEqualTo("CAPTURED");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand);
  }

  /**
   * P4: a delivered order in cash whose cash was recorded gets its replacement: its cash stays collected, nothing is
   * owed and nothing is paid back.
   */
  @Test
  void anOrderInCashWithItsCashRecordedGetsAReplacementAndOwesNothing() {
    Placed order = accepting.askedInCashCollected(shopper);
    String sku = cancelling.sku();

    assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);

    assertThat(replacing.factsOf(order))
        .isEqualTo(
            new Facts(
                "REPLACEMENT_DUE",
                "COD_COLLECTED",
                append(ASKED_IN_CASH, "RETURN_REQUESTED REPLACEMENT_DUE ADMIN"),
                List.of("DELIVERED true false"),
                1,
                List.of(),
                "RETURNED",
                List.of("COMMITTED " + sku + " 1"),
                "COMMITTED",
                List.of(sku + " 1"),
                List.of(),
                1,
                0,
                List.of("1 1")));
    JsonNode read = replacing.adminRead(order);
    assertThat(read.required("paymentStatus").asString()).isEqualTo("COD_COLLECTED");
    assertThat(read.required("mayRecordCash").asBoolean()).isFalse();
    assertThat(read.required("mayRecordPayback").asBoolean()).as("nothing is owed").isFalse();
    assertThat(database.queryForObject("SELECT count(*) FROM orders.cash_paybacks WHERE order_id = ?", Integer.class, order.id().value()))
        .isZero();
  }

  /**
   * P5: a delivered order in cash whose cash nobody recorded gets no replacement, nothing changes, and the units held
   * for it go back. Its key is over then; once the cash is recorded, a new press is accepted.
   */
  @Test
  void anOrderInCashWhoseCashIsNotRecordedWaitsForIt() {
    Placed order = accepting.askedInCash(shopper);
    Facts before = replacing.factsOf(order);
    int held = cancelling.held();
    assertThat(accepting.movesOf(order)).containsExactly("DELIVERED");
    UUID key = UUID.randomUUID();

    assertRefused(replacing.allBack(order, key), 409, "cash_not_recorded");

    assertThat(replacing.factsOf(order)).isEqualTo(before);
    assertThat(before.payment()).isEqualTo("COD_PENDING");
    assertThat(cancelling.held()).as("the units held for it went back").isEqualTo(held);
    assertThat(replacing.reservationsOf(order)).containsExactly("CONSUMED", "RELEASED");
    assertThat(cancelling.published("order.hold_replacement_stock", order)).as("no event").isZero();
    Delivering.assertCollected(accepting.delivering.recordCash(order, UUID.randomUUID()), order);
    assertThat(accepting.movesOf(order)).containsExactly("RETURNED", "REPLACEMENT_DUE", "DELIVERED");

    assertRefused(replacing.allBack(order, key), 409, "order_status_changed");
    assertThat(replacing.factsOf(order).status()).isEqualTo("RETURN_REQUESTED");

    assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);
    Facts after = replacing.factsOf(order);
    assertThat(after.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(after.payment()).isEqualTo("COD_COLLECTED");
    assertThat(after.emails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held + 1);
  }

  /**
   * P6: the shop has too few free units of the phone: no replacement, nothing changes and nothing stays held. The
   * admin may accept the return with a refund instead.
   */
  @Test
  void aReplacementThatTheShopCannotSendIsRefusedAndARefundStillWorks() {
    Placed order = accepting.askedAndPaid(shopper).order();
    cancelling.leaveFree(0);
    Facts before = replacing.factsOf(order);
    int held = cancelling.held();

    assertRefused(replacing.allBack(order, UUID.randomUUID()), 409, "replacement_out_of_stock");

    assertThat(replacing.factsOf(order)).isEqualTo(before);
    assertThat(cancelling.free()).isZero();
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(replacing.reservationsOf(order)).as("nothing was held").containsExactly("CONSUMED");

    Accepting.assertAccepted(accepting.allBack(order, UUID.randomUUID()), order);
    Facts refunded = replacing.factsOf(order);
    assertThat(refunded.status()).isEqualTo("RETURNED");
    assertThat(refunded.replacement()).isEqualTo("-");
    assertThat(refunded.holding()).isEmpty();
    assertThat(refunded.emails()).isZero();
    assertThat(refunded.returnedEmails()).isOne();
  }

  /**
   * P7: an admin replaces only from RETURN_REQUESTED, and the table says so before anything of the order is read. A
   * return declined since the page showed it gets no replacement, and nothing is held.
   */
  @Test
  void aReplacementIsAcceptedOnlyWhileTheReturnIsAskedFor() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts asked = replacing.factsOf(order);

    for (String from :
        List.of(
            "PENDING_PAYMENT",
            "CONFIRMED",
            "PACKED",
            "SHIPPED",
            "DELIVERED",
            "RTO",
            "RETURNED",
            "REPLACEMENT_DUE",
            "CANCELLED")) {
      assertThat(
              statements.causedBy(
                  () ->
                      assertRefused(
                          Replacing.replace(admin, order.number(), from, List.of(1), null, key()),
                          409,
                          "illegal_transition"),
                  "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    assertThat(replacing.factsOf(order)).isEqualTo(asked);

    Placed declined = accepting.askedAndPaid(shopper).order();
    Returning.assertDeclined(accepting.returning.decline(declined, "The seal is broken.", UUID.randomUUID()), declined);
    Facts delivered = replacing.factsOf(declined);
    int held = cancelling.held();

    assertRefused(replacing.allBack(declined, UUID.randomUUID()), 409, "order_status_changed");

    assertThat(replacing.factsOf(declined)).isEqualTo(delivered);
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(replacing.reservationsOf(declined)).containsExactly("CONSUMED", "RELEASED");
  }

  /**
   * P8: a body without its status or its units, an unknown status, a long note, no key, units back that do not fit
   * the order, and a number that no order has. Nothing changes, and nothing is held.
   */
  @Test
  void aRequestThatDoesNotFitChangesNothing() {
    Placed order = accepting.askedWithTwoLines(shopper).order();
    Facts before = replacing.factsOf(order);
    int held = cancelling.held();
    String path = "/api/v1/admin/orders/" + order.number() + "/return-replacement";
    Browser browser = admin.browser();

    List<Answer> answers =
        List.of(
            Replacing.replace(admin, order.number(), null, List.of(1, 2), null, key()),
            Replacing.replace(admin, order.number(), "RETURN_REQUESTED", null, null, key()),
            Replacing.replace(admin, order.number(), "CHECKED", List.of(1, 2), null, key()),
            Replacing.replace(admin, order.number(), "RETURN_REQUESTED", List.of(), null, key()),
            Replacing.replace(admin, order.number(), "RETURN_REQUESTED", List.of(0, 0), "x".repeat(501), key()),
            browser.post(path, Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1, 2))),
            browser.postOnce(path, "not-a-key", Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1, 2))));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertRefused(replacing.replace(order, List.of(1), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(replacing.replace(order, List.of(1, 2, 0), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(replacing.replace(order, List.of(2, 2), null, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(replacing.replace(order, Arrays.asList(1, null), NOTE, UUID.randomUUID()), 400, "units_back_invalid");
    assertRefused(replacing.replace(order, List.of(1, 1), null, UUID.randomUUID()), 400, "write_off_note_needed");
    assertRefused(
        Replacing.replace(admin, "PK0001-99999", "RETURN_REQUESTED", List.of(1), null, key()), 404, "order_not_found");

    assertThat(replacing.factsOf(order)).isEqualTo(before);
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(replacing.reservationsOf(order)).containsExactly("CONSUMED");
  }

  /** P9: only an admin who entered the code accepts a return with a replacement. */
  @Test
  void onlyAnAdminWithTheCodeSendsAReplacement() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts before = replacing.factsOf(order);
    String key = key();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Replacing.replace(who, order.number(), "RETURN_REQUESTED", List.of(1), null, key).status())
          .isEqualTo(403);
    }
    assertThat(
            new Browser(port)
                .postOnce(
                    "/api/v1/admin/orders/" + order.number() + "/return-replacement",
                    key,
                    Map.of("from", "RETURN_REQUESTED", "unitsBack", List.of(1)))
                .status())
        .isEqualTo(401);
    assertThat(replacing.factsOf(order)).isEqualTo(before);
    assertThat(replacing.reservationsOf(order)).containsExactly("CONSUMED");
  }

  /**
   * P10: the same press again gets the first answer, holds nothing more and changes nothing. The same key with other
   * units or another note, the key that asked for the return, and the key of an accept of another order are refused,
   * and hold nothing. A new key once the order is replaced is told that the order moved, not that a replacement is
   * still being accepted, and holds nothing either.
   */
  @Test
  void aReplacementSentTwiceGetsItsFirstAnswer() {
    Placed order = accepting.delivering.deliveredInCash(shopper);
    UUID asking = UUID.randomUUID();
    Returning.assertAsked(accepting.returning.ask(order, Accepting.REASON, null, asking), order);
    Delivering.assertCollected(accepting.delivering.recordCash(order, UUID.randomUUID()), order);
    UUID key = UUID.randomUUID();
    Answer first = replacing.replace(order, List.of(1), NOTE, key);
    assertReplaced(first, order);
    Facts replaced = replacing.factsOf(order);
    int held = cancelling.held();

    Answer again = replacing.replace(order, List.of(1), NOTE, key);

    assertReplaced(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(replacing.factsOf(order)).isEqualTo(replaced);
    assertThat(replaced.emails()).isOne();
    assertRefused(replacing.replace(order, List.of(0), NOTE, key), 400, "move_key_reused");
    assertRefused(replacing.replace(order, List.of(1), "Another note.", key), 400, "move_key_reused");
    assertRefused(replacing.replace(order, List.of(1), null, key), 400, "move_key_reused");
    assertRefused(replacing.replace(order, List.of(1), NOTE, asking), 400, "move_key_reused");
    assertRefused(Accepting.accept(admin, order.number(), "RETURN_REQUESTED", List.of(1), NOTE, key.toString()), 400, "move_key_reused");
    assertRefused(replacing.replace(order, List.of(1), NOTE, UUID.randomUUID()), 409, "order_status_changed");
    assertThat(replacing.factsOf(order)).isEqualTo(replaced);
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(replacing.reservationsOf(order)).containsExactly("RETURNED", "COMMITTED");
    for (String listener :
        List.of("order.hold_replacement_stock", "order.restock_replaced_order", "order.replacement_due_email")) {
      assertThat(cancelling.published(listener, order)).as(listener).isOne();
    }
  }

  /**
   * P11: the admin's answer offers the replacement beside the refund while the return waits, online and in cash with
   * its cash recorded, and once it is replaced only the replacement's shipping (#435): what came back of each line,
   * the same invoice, no credit note, nothing to refund.
   */
  @Test
  void theAdminsAnswerFollowsTheReplacement() {
    Placed online = accepting.askedAndPaid(shopper).order();
    Placed cash = accepting.askedInCashCollected(shopper);
    for (Placed order : List.of(online, cash)) {
      assertThat(accepting.movesOf(order)).containsExactly("RETURNED", "REPLACEMENT_DUE", "DELIVERED");
      String invoice = replacing.adminRead(order).required("invoiceNumber").asString();

      assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);
      replacing.factsOf(order);

      JsonNode back = replacing.adminRead(order);
      assertThat(back.required("status").asString()).isEqualTo("REPLACEMENT_DUE");
      assertThat(back.required("allowedMoves").valueStream().map(JsonNode::asString))
          .containsExactly("REPLACEMENT_SHIPPED");
      assertThat(back.required("refundIfReturnedPaise").isNull()).isTrue();
      assertThat(back.required("returnAsked").isNull()).isTrue();
      assertThat(back.required("returned")).hasSize(1);
      assertThat(back.required("returned").get(0).required("unitsBack").asInt()).isOne();
      assertThat(back.required("creditNoteNumber").isNull()).isTrue();
      assertThat(back.required("invoiceNumber").asString()).isEqualTo(invoice);
    }
    assertThat(replacing.adminRead(online).required("paymentStatus").asString()).isEqualTo("CAPTURED");
    assertThat(replacing.adminRead(cash).required("paymentStatus").asString()).isEqualTo("COD_COLLECTED");
  }

  /** P12: the shopper's own order waits for its replacement, with the move in its history and no credit note. */
  @Test
  void theShopperSeesTheReplacementComing() {
    Placed order = accepting.askedAndPaid(shopper).order();

    JsonNode replaced = assertReplaced(replacing.allBack(order, UUID.randomUUID()), order);
    replacing.factsOf(order);

    JsonNode read = Cancelling.read(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("REPLACEMENT_DUE");
    assertThat(read.required("paymentStatus").asString()).isEqualTo("CAPTURED");
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("to").asString()).isEqualTo("REPLACEMENT_DUE");
    assertThat(last.has("note")).isFalse();
    assertThat(Instant.parse(last.required("at").asString()))
        .isEqualTo(Instant.parse(replaced.required("acceptedAt").asString()));
    assertThat(read.required("creditNoteNumber").isNull()).isTrue();
    assertThat(read.required("invoiceNumber").asString()).startsWith("PK/");
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }
}
