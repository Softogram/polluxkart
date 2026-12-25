package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.withoutRequestId;
import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancelAsAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * An admin cancels an order that is not shipped yet (#153), over HTTP as the admin's page of the order asks for it, with
 * orders placed through the checkout and paid at the stand-in of Razorpay. What follows the cancel runs after it, so
 * every check of it waits for the listeners. The ids are those of
 * docs/design/test/issue-153-admin-cancels-with-refund.md.
 */
@IntegrationTest
class AdminCancelsTest {

  private static final JsonMapper JSON = new JsonMapper();

  /** The admin's own words, for the shop, which no shopper ever reads. */
  private static final String NOTE = "Rahul at the warehouse found the box crushed.";

  private static final List<String> PAID = List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperInLucknowAndAnAdmin() {
    cancelling = new Cancelling(shop, people, port);
    shopper = cancelling.shopper();
    admin = people.admin(port);
  }

  @AfterEach
  void asANewShopHasIt() {
    cancelling.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** A1: a confirmed order paid online is cancelled, its stock goes back, and all its money goes back once. */
  @Test
  void aPaidOrderIsCancelledAndAllOfItsMoneyGoesBack() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    long total = totalOf(order);
    int held = cancelling.held();
    assertThat(cancelling.factsOf(order)).isEqualTo(new Facts("CONFIRMED", "CAPTURED", "COMMITTED", PAID, List.of(), 0));

    JsonNode cancelled =
        assertCancelled(cancel(order, "CONFIRMED", "OUT_OF_STOCK", NOTE, UUID.randomUUID()), order);

    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED ADMIN"),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(cancelling.held()).as("its unit can be sold again").isEqualTo(held - 1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment()))
        .singleElement()
        .satisfies(made -> assertThat(made.path("amount").asLong()).isEqualTo(total));
    UUID move = cancelling.cancelOf(order);
    assertThat(cancelling.refundKeysOf(order)).containsExactly(CancelledOrders.keyOf(move, paid.attempt()));
    Map<String, Object> row =
        database.queryForMap(
            "SELECT actor, actor_id, note, reason, at FROM orders.order_status_history WHERE id = ?", move);
    assertThat(row)
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("note", NOTE)
        .containsEntry("reason", "OUT_OF_STOCK");
    assertThat(Instant.parse(cancelled.required("cancelledAt").asString()))
        .isEqualTo(((Timestamp) row.get("at")).toInstant());
    await().atMost(Duration.ofSeconds(20)).until(() -> audited(move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    OutgoingEmail email = cancelling.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " is cancelled");
    assertThat(email.text())
        .startsWith(
            "We are sorry: we have cancelled order "
                + order.number()
                + ", because we cannot send it. The item is out of stock, or the one we have is damaged.\n\n"
                + "We have started the refund of ₹29,999 back to the account or card that you paid with.")
        .doesNotContain(NOTE, "Rahul", "as you asked", "cash");
    assertThat(email.html()).doesNotContain(NOTE, "Rahul");
    JsonNode after = read(order);
    assertThat(after.required("status").asString()).isEqualTo("CANCELLED");
    assertThat(after.required("allowedMoves")).isEmpty();
    assertThat(after.required("refundIfCancelledPaise").isNull()).isTrue();
    JsonNode step = after.required("history").get(2);
    assertThat(step.required("reason").asString()).isEqualTo("OUT_OF_STOCK");
    assertThat(step.required("note").asString()).isEqualTo(NOTE);
    assertThat(step.required("byId").asString()).isEqualTo(admin.id().toString());
    JsonNode shoppers = Cancelling.read(shopper, order);
    assertThat(shoppers.required("status").asString()).isEqualTo("CANCELLED");
    assertThat(JSON.writeValueAsString(shoppers)).as("the shopper's page").doesNotContain(NOTE, "OUT_OF_STOCK");
  }

  /** A2: a packed order in cash is cancelled, and its committed unit goes back on the shelf; no money moves. */
  @Test
  void aPackedCashOrderIsCancelledAndItsStockGoesBack() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    int held = cancelling.held();

    assertCancelled(cancel(order, "PACKED", "ADDRESS_NOT_REACHABLE", NOTE, UUID.randomUUID()), order);

    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "COD_PENDING",
                "RELEASED",
                List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED CANCELLED ADMIN"),
                List.of(),
                1));
    assertThat(cancelling.held()).isEqualTo(held - 1);
    assertThat(cancelling.emailOf(order).text())
        .startsWith(
            "We are sorry: we have cancelled order "
                + order.number()
                + ", because we cannot deliver to its address.\n\n"
                + "It was to be paid in cash on delivery, so you pay nothing for it.")
        .doesNotContain("₹", "refund", NOTE);
    assertThat(cancelling.published("order.refund_cancelled_order", order)).as("asked, and nothing was taken").isOne();
  }

  /**
   * A3: from a status that an admin may not cancel from, the cancel is refused before anything of the order is read,
   * and alike for a number that no order has.
   */
  @Test
  void anAdminMayNotCancelFromAnyOtherStatus() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    Facts packed = cancelling.factsOf(order);

    for (String from : List.of("PENDING_PAYMENT", "SHIPPED", "DELIVERED", "CANCELLED", "RETURN_REQUESTED", "RETURNED", "RTO")) {
      assertThat(statements.causedBy(() -> refused(cancel(order, from, "OTHER", NOTE, UUID.randomUUID()), 409, "illegal_transition"), "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    Answer ours = cancel(order, "SHIPPED", "OTHER", NOTE, UUID.randomUUID());
    Answer none = cancelAsAdmin(admin, "PK0001-99999", "SHIPPED", "OTHER", NOTE, UUID.randomUUID().toString());
    refused(none, 409, "illegal_transition");
    assertThat(withoutRequestId(ours.body())).isEqualTo(withoutRequestId(none.body()));

    assertThat(cancelling.factsOf(order)).isEqualTo(packed);
  }

  /** A4: the page showed a packed order, which was shipped meanwhile. */
  @Test
  void anOrderThatWasShippedSinceThePageShowedItIsNotCancelled() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    ship(order);
    Facts shipped = cancelling.factsOf(order);

    refused(cancel(order, "PACKED", "OUT_OF_STOCK", NOTE, UUID.randomUUID()), 409, "order_status_changed");

    assertThat(cancelling.factsOf(order)).isEqualTo(shipped);
    assertThat(shipped.status()).isEqualTo("SHIPPED");
    JsonNode read = read(order);
    assertThat(read.required("allowedMoves").valueStream().map(JsonNode::asString)).containsExactly("DELIVERED", "RTO");
  }

  /** A5: a request that the page never sends changes nothing. */
  @Test
  void aBadRequestChangesNothing() {
    Placed order = cancelling.inCash(shopper);
    Facts before = cancelling.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/cancellation";
    Browser browser = admin.browser();
    Map<String, String> whole = Map.of("from", "CONFIRMED", "reason", "OTHER", "note", NOTE);

    List<Answer> answers =
        List.of(
            cancel(order, "CONFIRMED", null, NOTE, UUID.randomUUID()),
            cancel(order, "CONFIRMED", "LOST_IN_THE_POST", NOTE, UUID.randomUUID()),
            cancel(order, "CONFIRMED", "OTHER", null, UUID.randomUUID()),
            cancel(order, "CONFIRMED", "OTHER", " \n\t ", UUID.randomUUID()),
            cancel(order, "CONFIRMED", "OTHER", "a".repeat(501), UUID.randomUUID()),
            cancel(order, null, "OTHER", NOTE, UUID.randomUUID()),
            browser.post(path, whole),
            browser.postOnce(path, "not-a-key", whole));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(cancelling.factsOf(order)).isEqualTo(before);
    assertCancelled(cancel(order, "CONFIRMED", "OTHER", "न".repeat(500), UUID.randomUUID()), order);
  }

  /** A6: a number that no order has. */
  @Test
  void aNumberThatNoOrderHasIsNotFound() {
    Answer answer = cancelAsAdmin(admin, "PK0001-99999", "CONFIRMED", "OTHER", NOTE, UUID.randomUUID().toString());

    refused(answer, 404, "order_not_found");
  }

  /** A7: only an admin who entered the code cancels; a shopper, somebody signed out and an admin without it do not. */
  @Test
  void onlyAnAdminWithTheCodeCancels() {
    Placed order = cancelling.inCash(shopper);
    Facts before = cancelling.factsOf(order);
    String key = UUID.randomUUID().toString();

    Answer byTheShopper = cancelAsAdmin(shopper.person(), order.number(), "CONFIRMED", "OTHER", NOTE, key);
    Answer withoutTheCode =
        cancelAsAdmin(people.adminWithoutCode(port), order.number(), "CONFIRMED", "OTHER", NOTE, key);
    Answer signedOut =
        new Browser(port)
            .postOnce(
                "/api/v1/admin/orders/" + order.number() + "/cancellation",
                key,
                Map.of("from", "CONFIRMED", "reason", "OTHER", "note", NOTE));

    assertThat(byTheShopper.status()).isEqualTo(403);
    assertThat(withoutTheCode.status()).isEqualTo(403);
    assertThat(signedOut.status()).isEqualTo(401);
    assertThat(byTheShopper.body()).doesNotContain(order.number());
    assertThat(cancelling.factsOf(order)).isEqualTo(before);
  }

  /** A8: the key of one cancel, with another reason or another note, is a mistake of the page, and changes nothing. */
  @Test
  void theKeyOfACancelCannotBeUsedWithAnotherReasonOrNote() {
    Placed order = cancelling.inCash(shopper);
    UUID key = UUID.randomUUID();
    assertCancelled(cancel(order, "CONFIRMED", "SHOPPER_ASKED", NOTE, key), order);
    Facts cancelled = cancelling.factsOf(order);

    refused(cancel(order, "CONFIRMED", "OTHER", NOTE, key), 400, "move_key_reused");
    refused(cancel(order, "CONFIRMED", "SHOPPER_ASKED", "Another note.", key), 400, "move_key_reused");

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
  }

  /** A9: the same request again, after the order was refunded, gets the first answer, and nothing more. */
  @Test
  void theSameCancelAgainGetsTheSameAnswer() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    UUID key = UUID.randomUUID();
    Answer first = cancel(order, "CONFIRMED", "SHOPPER_ASKED", NOTE, key);
    assertCancelled(first, order);
    Facts cancelled = cancelling.factsOf(order);
    assertThat(cancelled.payment()).isEqualTo("REFUNDED");

    Answer again = cancel(order, "CONFIRMED", "SHOPPER_ASKED", NOTE, key);

    assertCancelled(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(cancelling.published("order.refund_cancelled_order", order)).isOne();
    assertThat(cancelling.published("order.order_cancelled_email", order)).isOne();
  }

  /**
   * A10, A12: an order that two tabs paid: the second payment went back by itself (#144), so the page names one total,
   * and the cancel gives back the payment that the order kept, once.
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
    long total = totalOf(order);
    cancelling.factsOf(order);
    JsonNode before = read(order);
    assertThat(before.required("refundIfCancelledPaise").asLong()).isEqualTo(total);
    assertThat(before.required("allowedMoves").valueStream().map(JsonNode::asString))
        .containsExactly("PACKED", "CANCELLED");

    assertCancelled(cancel(order, "CONFIRMED", "SHOPPER_ASKED", NOTE, UUID.randomUUID()), order);

    Facts facts = cancelling.factsOf(order);
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.refunds()).containsExactly(total + " PROCESSED PAID_TWICE", total + " PROCESSED CANCELLED");
    assertThat(RazorpayStandIn.refunds(one.payment())).hasSize(1);
    assertThat(RazorpayStandIn.refunds(two.payment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order))
        .containsExactly(
            LatePayments.refundKeyOf(cancelling.attemptOf(order, 2)),
            CancelledOrders.keyOf(cancelling.cancelOf(order), cancelling.attemptOf(order, 1)));
    assertThat(cancelling.emailOf(order).text())
        .startsWith("We have cancelled order " + order.number() + ", as you asked us to.\n\n")
        .contains("We have started the refund of ₹29,999 back")
        .doesNotContain("₹59,998");
  }

  /** A11: the email of each reason says it in the shopper's own words, and never the admin's note. */
  @Test
  void eachReasonsEmailSaysWhy() {
    Map<CancelReason, String> said =
        Map.of(
            CancelReason.OUT_OF_STOCK, ", because we cannot send it. The item is out of stock",
            CancelReason.SHOPPER_ASKED, ", as you asked us to.",
            CancelReason.ADDRESS_NOT_REACHABLE, ", because we cannot deliver to its address.",
            CancelReason.SUSPECTED_FRAUD, ", because we could not confirm it.",
            CancelReason.OTHER, ".\n\n");
    for (CancelReason reason : CancelReason.values()) {
      Placed order = cancelling.inCash(shopper);

      assertCancelled(cancel(order, "CONFIRMED", reason.name(), NOTE, UUID.randomUUID()), order);

      cancelling.factsOf(order);
      OutgoingEmail email = cancelling.emailOf(order);
      String sorry = reason == CancelReason.SHOPPER_ASKED ? "We have" : "We are sorry: we have";
      assertThat(email.text())
          .as("%s", reason)
          .startsWith(sorry + " cancelled order " + order.number() + said.get(reason))
          .doesNotContain(NOTE, "fraud", "Fraud", "as you asked.");
      assertThat(email.html()).as("%s", reason).doesNotContain(NOTE, "fraud", "Fraud");
    }
  }

  /** A13: the use of a coupon by an order that an admin cancelled is given back (#162). */
  @Test
  void theCouponOfACancelledOrderIsGivenBack() {
    Placed order = cancelling.waitingWithCoupon(shopper);
    Paying.assertPaid(Paying.check(shopper.person(), order, Paying.paid(cancelling.paying.begin(shopper.person(), order))));
    await().atMost(Duration.ofSeconds(20)).until(() -> "USED".equals(couponUseOf(order)));

    assertCancelled(cancel(order, "CONFIRMED", "SHOPPER_ASKED", NOTE, UUID.randomUUID()), order);

    await().atMost(Duration.ofSeconds(20)).until(() -> "RELEASED".equals(couponUseOf(order)));
    assertThat(cancelling.factsOf(order).payment()).isEqualTo("REFUNDED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private Answer cancel(Placed order, String from, String reason, String note, UUID key) {
    return cancelAsAdmin(admin, order.number(), from, reason, note, key.toString());
  }

  private Answer refused(Answer answer, int status, String code) {
    Paying.assertRefused(answer, status, code);
    return answer;
  }

  /** The order as the admin's page reads it. */
  private JsonNode read(Placed order) {
    Answer answer = admin.browser().get("/api/v1/admin/orders/" + order.number());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** An admin hands the packed order to the courier, as #149 will. */
  private void ship(Placed order) {
    cancelling.states.move(
        new Move(
            order.id(),
            OrderStatus.PACKED,
            OrderStatus.SHIPPED,
            Mover.admin(Cancelling.ADMIN),
            null,
            UUID.randomUUID()));
  }

  private long totalOf(Placed order) {
    return database.queryForObject(
        "SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }

  private boolean audited(UUID move) {
    return database.queryForObject("SELECT count(*) FROM audit.audit_log WHERE id = ?", Integer.class, move) == 1;
  }

  private String couponUseOf(Placed order) {
    List<String> found =
        database.queryForList(
            "SELECT status FROM promotion.coupon_redemptions WHERE order_id = ?", String.class, order.id().value());
    return found.isEmpty() ? null : found.getFirst();
  }

  private String emailOf(Shopper who) {
    return database.queryForObject(
        "SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }
}
