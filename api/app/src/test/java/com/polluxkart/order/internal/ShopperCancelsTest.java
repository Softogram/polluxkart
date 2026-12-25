package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.quote;
import static com.polluxkart.order.Checkout.withoutRequestId;
import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static com.polluxkart.order.internal.Cancelling.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import tools.jackson.databind.JsonNode;

/**
 * A shopper cancels their own order before it is packed (#137), over HTTP as the order's page asks for it, with orders
 * placed through the checkout and paid at the stand-in of Razorpay. The ids are those of
 * docs/design/test/issue-137-shopper-cancels-before-packing.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ShopperCancelsTest {

  private static final List<String> PLACED_IN_CASH = List.of("- CONFIRMED SHOPPER");
  private static final List<String> PAID =
      List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperInLucknow() {
    cancelling = new Cancelling(shop, people, port);
    shopper = cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    cancelling.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** C1, C12: a confirmed cash order is cancelled, its stock goes back, and the shopper is told. */
  @Test
  void aCashOrderIsCancelledAndItsStockGoesBack() {
    Placed order = cancelling.inCash(shopper);
    int held = cancelling.held();
    assertThat(cancelling.factsOf(order))
        .isEqualTo(new Facts("CONFIRMED", "COD_PENDING", "COMMITTED", PLACED_IN_CASH, List.of(), 0));
    assertThat(read(shopper, order).required("cancellable").asBoolean()).isTrue();

    JsonNode cancelled = assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "COD_PENDING",
                "RELEASED",
                List.of("- CONFIRMED SHOPPER", "CONFIRMED CANCELLED SHOPPER"),
                List.of(),
                1));
    assertThat(cancelling.held()).as("its unit can be sold again").isEqualTo(held - 1);
    UUID move = cancelling.cancelOf(order);
    assertThat(Instant.parse(cancelled.required("cancelledAt").asString())).isEqualTo(atOf(move));
    await().atMost(Duration.ofSeconds(20)).until(() -> audited(move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "CUSTOMER")
        .containsEntry("actor_id", shopper.person().id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    OutgoingEmail email = cancelling.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " is cancelled");
    assertThat(email.text())
        .contains("Order " + order.number() + " is cancelled, as you asked.")
        .contains("It was to be paid in cash on delivery, so you pay nothing for it.")
        .contains("/account/orders/" + order.number())
        .doesNotContain("₹", "refund", "Galaxy", "Lucknow");
    JsonNode after = read(shopper, order);
    assertThat(after.required("status").asString()).isEqualTo("CANCELLED");
    assertThat(after.required("cancellable").asBoolean()).isFalse();
    assertThat(cancelling.published("order.refund_cancelled_order", order)).as("asked, and nothing was taken").isOne();
  }

  /** C2: a paid order is cancelled, and all its money goes back once. */
  @Test
  void aPaidOrderIsCancelledAndAllOfItsMoneyGoesBack() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    long total = totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(new Facts("CONFIRMED", "CAPTURED", "COMMITTED", PAID, List.of(), 0));

    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED SHOPPER"),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment()))
        .singleElement()
        .satisfies(made -> assertThat(made.path("amount").asLong()).isEqualTo(total));
    UUID move = cancelling.cancelOf(order);
    assertThat(cancelling.refundKeysOf(order)).containsExactly(CancelledOrders.keyOf(move, paid.attempt()));
    assertThat(cancelling.emailOf(order).text())
        .contains("We have started the refund of ₹29,999 back to the account or card that you paid with.")
        .contains("within 7 working days")
        .doesNotContain("cash", "not paid");
    assertThat(refundProcessedEmails(order)).as("and when it is on its way").isOne();
    assertThat(read(shopper, order).required("paymentStatus").asString()).isEqualTo("REFUNDED");
  }

  /** C3: an order that waits for its payment is cancelled, and can no longer be paid or run out. */
  @Test
  void anOrderThatWaitsForItsPaymentIsCancelledAndCanNoLongerBePaid() {
    Expiring expiring = new Expiring(shop, people, port);
    expiring.takeWhatOthersLeft();
    Placed order = cancelling.waiting(shopper);
    cancelling.paying.begin(shopper.person(), order);
    JsonNode before = read(shopper, order);
    assertThat(before.required("payNow").asString()).isEqualTo("YES");
    assertThat(before.required("cancellable").asBoolean()).isTrue();

    assertCancelled(cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()), order);

    Facts cancelled =
        new Facts(
            "CANCELLED",
            "FAILED",
            "RELEASED",
            List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SHOPPER"),
            List.of(),
            1);
    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelling.emailOf(order).text())
        .contains("It was not paid yet. If money left your account for this order, it goes back to you")
        .doesNotContain("₹", "refund", "cash");
    JsonNode after = read(shopper, order);
    assertThat(after.required("payNow").asString()).isEqualTo("NOT_WAITING");
    assertThat(after.required("payBefore").isNull()).isTrue();
    assertThat(after.required("cancellable").asBoolean()).isFalse();
    Answer pay = PaymentCreationTest.pay(shopper.person().browser(), order.number(), UUID.randomUUID().toString());
    Paying.assertRefused(pay, 409, "order_not_awaiting_payment");

    expiring.runAfterTheHold(order);
    assertThat(expiring.askedAbout(order)).as("the job of #142 no longer looks at it").isZero();
    assertThat(expiring.ranOutEmailsOf(order)).isZero();
    assertThat(expiring.releasesOf(order)).isOne();
    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
  }

  /** C5: a cancelled cash order is no longer on its way, so the shopper may pay in cash again. */
  @Test
  void aCancelledCashOrderNoLongerCountsAgainstCash() {
    Placed first = cancelling.inCash(shopper);
    cancelling.inCash(shopper);
    add(shopper.person().browser(), phoneOf(first), 1);
    assertThat(cashRefusals()).containsExactly("CASH_ORDERS_AT_LIMIT");

    assertCancelled(cancel(shopper, first, "CONFIRMED", UUID.randomUUID()), first);

    assertThat(cashRefusals()).isEmpty();
  }

  /** C6, C12: from a packed order on, the shopper cannot cancel, and nothing changes, whose ever the order is. */
  @Test
  void aPackedOrderCannotBeCancelledByItsShopper() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    Facts packed = cancelling.factsOf(order);
    assertThat(packed.moves()).endsWith("CONFIRMED PACKED ADMIN");
    assertThat(read(shopper, order).required("cancellable").asBoolean()).isFalse();

    for (String from : List.of("PACKED", "SHIPPED", "DELIVERED", "CANCELLED", "RETURN_REQUESTED", "RETURNED", "RTO")) {
      Paying.assertRefused(cancel(shopper, order, from, UUID.randomUUID()), 409, "illegal_transition");
    }
    // Refused before anything is read: the same for another shopper's order and for a number that no order has.
    Shopper other = cancelling.shopper();
    Answer theirs = cancel(other, order, "PACKED", UUID.randomUUID());
    Answer none = cancel(other.person(), "PK0001-99999", "PACKED", UUID.randomUUID().toString());
    for (Answer answer : List.of(theirs, none)) {
      Paying.assertRefused(answer, 409, "illegal_transition");
    }
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));

    assertThat(cancelling.factsOf(order)).isEqualTo(packed);
  }

  /** C7: the page showed a confirmed order, which an admin packed meanwhile. */
  @Test
  void anOrderThatWasPackedSinceThePageShowedItIsNotCancelled() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    Facts packed = cancelling.factsOf(order);

    Paying.assertRefused(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), 409, "order_status_changed");

    assertThat(cancelling.factsOf(order)).isEqualTo(packed);
  }

  /** C8: another shopper cannot cancel the order, and learns nothing of it. */
  @Test
  void anotherShopperCannotCancelTheOrder() {
    Placed order = cancelling.inCash(shopper);
    Facts before = cancelling.factsOf(order);
    Shopper other = cancelling.shopper();

    Answer theirs = cancel(other, order, "CONFIRMED", UUID.randomUUID());
    Answer none = cancel(other.person(), "PK0001-99999", "CONFIRMED", UUID.randomUUID().toString());

    for (Answer answer : List.of(theirs, none)) {
      Paying.assertRefused(answer, 404, "order_not_found");
    }
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(theirs.body()).doesNotContain(order.number());
    assertThat(cancelling.factsOf(order)).isEqualTo(before);
  }

  /** C9: somebody signed out is asked to sign in. */
  @Test
  void somebodySignedOutIsAskedToSignIn() {
    Placed order = cancelling.inCash(shopper);
    Facts before = cancelling.factsOf(order);

    Answer answer =
        new Browser(port)
            .postOnce(
                "/api/v1/orders/" + order.number() + "/cancellation",
                UUID.randomUUID().toString(),
                Map.of("from", "CONFIRMED"));

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.code()).isEqualTo("unauthenticated");
    assertThat(cancelling.factsOf(order)).isEqualTo(before);
  }

  /** C10: a request that the page never sends changes nothing. */
  @Test
  void aBadRequestChangesNothing() {
    Placed order = cancelling.inCash(shopper);
    Facts before = cancelling.factsOf(order);
    String path = "/api/v1/orders/" + order.number() + "/cancellation";
    Browser browser = shopper.person().browser();

    List<Answer> answers =
        List.of(
            browser.post(path, Map.of("from", "CONFIRMED")),
            browser.postOnce(path, "not-a-key", Map.of("from", "CONFIRMED")),
            cancel(shopper.person(), order.number(), null, UUID.randomUUID().toString()),
            cancel(shopper.person(), order.number(), "LOST", UUID.randomUUID().toString()));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(cancelling.factsOf(order)).isEqualTo(before);
  }

  /** C11: while Razorpay has money of the waiting order, the cancel waits for it to be checked. */
  @Test
  void anOrderWhosePaymentIsBeingCheckedIsNotCancelled() {
    Placed order = cancelling.waiting(shopper);
    Report authorized =
        Paying.paid(cancelling.paying.begin(shopper.person(), order), Map.of("outcome", "authorized"));
    Paying.check(shopper.person(), order, authorized);
    Facts before = cancelling.factsOf(order);
    JsonNode read = read(shopper, order);
    assertThat(read.required("payNow").asString()).isEqualTo("BEING_CHECKED");
    assertThat(read.required("cancellable").asBoolean()).isFalse();

    Paying.assertRefused(
        cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()), 409, "payment_being_checked");

    assertThat(cancelling.factsOf(order)).isEqualTo(before);
    assertThat(before.status()).isEqualTo("PENDING_PAYMENT");
  }

  /** C13: the same request again, as a page that lost the answer sends it, gets the same answer, and nothing more. */
  @Test
  void theSameCancelAgainGetsTheSameAnswer() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    UUID key = UUID.randomUUID();
    Answer first = cancel(shopper, order, "CONFIRMED", key);
    assertCancelled(first, order);
    Facts cancelled = cancelling.factsOf(order);

    Answer again = cancel(shopper, order, "CONFIRMED", key);

    assertCancelled(again, order);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.refunds()).hasSize(1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(cancelling.published("order.refund_cancelled_order", order)).isOne();
  }

  /** C14: the key of one cancel, with another status, is refused. */
  @Test
  void theKeyOfACancelCannotBeUsedForAnother() {
    Placed order = cancelling.inCash(shopper);
    UUID key = UUID.randomUUID();
    assertCancelled(cancel(shopper, order, "CONFIRMED", key), order);
    Facts cancelled = cancelling.factsOf(order);

    Paying.assertRefused(cancel(shopper, order, "PENDING_PAYMENT", key), 400, "move_key_reused");

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
  }

  /**
   * C15: an order that two tabs paid gets both payments back, each once: the second by itself when it came (#144), and
   * the first by the cancel, whose email counts only that one.
   */
  @Test
  void anOrderPaidTwiceGetsBothPaymentsBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Report one = Paying.paid(first);
    Report two = Paying.paid(second);
    Paying.assertPaid(Paying.check(shopper.person(), order, one));
    Paying.assertRefused(Paying.check(shopper.person(), order, two), 409, "payment_being_checked");
    long total = totalOf(order);
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CONFIRMED");

    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    Facts facts = cancelling.factsOf(order);
    assertThat(facts.status()).isEqualTo("CANCELLED");
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.refunds()).containsExactly(total + " PROCESSED PAID_TWICE", total + " PROCESSED CANCELLED");
    assertThat(RazorpayStandIn.refunds(one.payment())).hasSize(1);
    assertThat(RazorpayStandIn.refunds(two.payment())).hasSize(1);
    UUID move = cancelling.cancelOf(order);
    assertThat(cancelling.refundKeysOf(order))
        .containsExactly(
            LatePayments.refundKeyOf(cancelling.attemptOf(order, 2)),
            CancelledOrders.keyOf(move, cancelling.attemptOf(order, 1)));
    assertThat(cancelling.emailOf(order).text())
        .contains("We have started the refund of ₹29,999 back")
        .doesNotContain("₹59,998");
  }

  /** C17: an admin's cancel and the shop's own are not a shopper's, and what follows them stays as it was. */
  @Test
  void anAdminsOrTheShopsCancelIsNotTheShoppers() {
    Paid paid = cancelling.paid(shopper);
    cancelling.states.move(
        new Move(
            paid.order().id(),
            OrderStatus.CONFIRMED,
            OrderStatus.CANCELLED,
            Mover.admin(Cancelling.ADMIN),
            "The shopper asked us to.",
            UUID.randomUUID()));
    Expiring expiring = new Expiring(shop, people, port);
    expiring.takeWhatOthersLeft();
    Placed waiting = cancelling.waiting(shopper);
    // A shopper who began paying is told when the time to pay ran out (#142).
    cancelling.paying.begin(shopper.person(), waiting);
    expiring.runAfterTheHold(waiting);

    assertThat(cancelling.factsOf(paid.order()))
        .as("an admin's cancel asks for no refund before #153")
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "CAPTURED",
                "COMMITTED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED ADMIN"),
                List.of(),
                0));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
    assertThat(cancelling.factsOf(waiting))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "FAILED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SYSTEM"),
                List.of(),
                0));
    assertThat(expiring.releasesOf(waiting)).as("given back once, by #142").isOne();
    assertThat(expiring.ranOutEmailsOf(waiting)).isOne();
  }

  /** C18: a cash order cancelled before its stock was committed raises no alarm. */
  @Test
  void aCashOrderCancelledBeforeItsCommitRaisesNoAlarm(CapturedOutput output) {
    Placed order = cancelling.inCash(shopper);
    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);
    cancelling.factsOf(order);

    // As if the listener of the order's placing came only now, after the cancel gave its stock back. It runs on a
    // thread of its own, as every listener does.
    shop.getBean(CommitCashOrders.class)
        .on(new OrderPlaced(order.id(), order.number(), order.shopper(), Instant.now()));

    String id = order.id().value().toString();
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                Logs.withEvent(output, "cash_order_cancelled_before_commit").stream()
                    .anyMatch(line -> line.path("orderId").asString().equals(id)));
    assertThat(Logs.withEvent(output, "cash_order_lost_its_stock"))
        .noneSatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(id));
    assertThat(cancelling.factsOf(order).stock()).isEqualTo("RELEASED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private List<String> cashRefusals() {
    JsonNode quote = quote(shopper.person().browser(), shopper.home(), "CASH_ON_DELIVERY");
    List<String> names = new ArrayList<>();
    for (JsonNode refusal : quote.required("cash").required("refusals")) {
      names.add(refusal.asString());
    }
    return names;
  }

  private String phoneOf(Placed order) {
    return database.queryForObject(
        "SELECT sku_id::text FROM orders.order_items WHERE order_id = ? AND position = 1", String.class, order.id().value());
  }

  private long totalOf(Placed order) {
    return database.queryForObject(
        "SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }

  private Instant atOf(UUID move) {
    return database
        .queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
        .toInstant();
  }

  private boolean audited(UUID move) {
    return database.queryForObject("SELECT count(*) FROM audit.audit_log WHERE id = ?", Integer.class, move) == 1;
  }

  private int refundProcessedEmails(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key IN"
            + " (SELECT 'order.refund_processed/' || id FROM payment.refunds WHERE order_id = ?)",
        Integer.class,
        order.id().value());
  }

  private String emailOf(Shopper who) {
    return database.queryForObject(
        "SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }
}
