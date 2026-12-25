package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Expiring.A_SECOND;
import static com.polluxkart.order.internal.Expiring.CANCELLED;
import static com.polluxkart.order.internal.Expiring.HOLD;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.Paying.paid;
import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/**
 * Payments that run out (#142): which orders the job takes, what it finds of their money at the stand-in of Razorpay,
 * and what follows for the order, its stock and its shopper. The ids are those of
 * docs/design/test/issue-142-payment-expiry-job.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentExpiryTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InventoryApi inventory;
  @Autowired private OrderStates states;
  @Autowired private PaymentApi realPayments;
  @Autowired private ExpiredOrders expiredOrders;

  private Expiring expiring;
  private Paying paying;
  private Person shopper;

  @BeforeEach
  void aJobThatTookWhatOthersLeft() {
    expiring = new Expiring(shop, people, port);
    paying = expiring.paying;
    shopper = people.shopper(port);
    expiring.takeWhatOthersLeft();
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  // Which orders

  /** D1, E1: an order that nobody tried to pay is cancelled after its hold, its unit freed, and nobody emailed. */
  @Test
  void anUnpaidOrderIsCancelledAfterItsHold() {
    Placed order = paying.waiting(shopper);
    int freeBefore = freeUnitsBesides(order);

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.noteOfTheCancel(order)).isEqualTo("The time to pay ran out.");
    assertThat(expiring.releasesOf(order)).isOne();
    assertThat(freeUnitsBesides(order)).isEqualTo(freeBefore + 1);
    assertThat(expiring.askedAbout(order)).isOne();
    assertThat(expiring.ranOutEmailsOf(order)).isZero();
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key LIKE ?",
                Integer.class,
                "%" + order.id().value()))
        .as("no email of any kind")
        .isZero();
  }

  /** D2: exactly 30 minutes after placing, and a second before, an order is left alone. */
  @Test
  void anOrderIsLeftAloneUntilItsHoldIsOver() {
    // In the past, so that the history, which the shop's own clock writes, keeps its order.
    Instant placed = Instant.now().minusSeconds(5).truncatedTo(ChronoUnit.MILLIS);
    Placed first = paying.waitingSince(shopper, placed);
    Placed second = paying.waitingSince(shopper, placed.plus(A_SECOND));

    expiring.runAt(placed.plus(HOLD));

    assertThat(paying.factsOf(first)).isEqualTo(WAITING);
    assertThat(paying.factsOf(second)).isEqualTo(WAITING);
    assertThat(expiring.askedAbout(first) + expiring.askedAbout(second)).isZero();

    expiring.runAt(placed.plus(HOLD).plus(A_SECOND));

    assertThat(paying.factsOf(first)).isEqualTo(CANCELLED);
    assertThat(paying.factsOf(second)).as("exactly 30 minutes").isEqualTo(WAITING);

    expiring.runAt(placed.plus(HOLD).plus(A_SECOND).plus(A_SECOND));

    assertThat(paying.factsOf(second)).isEqualTo(CANCELLED);
  }

  /** D3: an order paid in cash, a confirmed one and a cancelled one are never due, however old. */
  @Test
  void onlyAnOrderThatWaitsForItsPaymentIsDue() {
    UserId of = new UserId(shopper.id());
    Instant longAgo = Instant.now().minus(Duration.ofHours(2)).truncatedTo(ChronoUnit.MILLIS);
    Placed cash = paying.walk.placedAt(true, of, longAgo, UUID.randomUUID());
    Placed confirmed = paying.walk.placedAt(false, of, longAgo, UUID.randomUUID());
    paying.walk.walked(confirmed, OrderStatus.CONFIRMED, false, new UserId(UUID.randomUUID()));
    Placed cancelled = paying.walk.placedAt(false, of, longAgo, UUID.randomUUID());
    states.move(
        new Move(
            cancelled.id(),
            OrderStatus.PENDING_PAYMENT,
            OrderStatus.CANCELLED,
            Mover.shopper(of),
            null,
            UUID.randomUUID()));
    List<OrderWalk.Trail> before = List.of(cash, confirmed, cancelled).stream().map(paying.walk::trailOf).toList();

    expiring.runAt(Instant.now().plus(HOLD).plus(A_SECOND));

    for (Placed order : List.of(cash, confirmed, cancelled)) {
      assertThat(expiring.askedAbout(order)).isZero();
      assertThat(expiring.checksOf(order)).isZero();
    }
    assertThat(List.of(cash, confirmed, cancelled).stream().map(paying.walk::trailOf).toList()).isEqualTo(before);
  }

  /** D4: a run after the cancel changes nothing, and asks nothing. */
  @Test
  void aCancelledOrderIsNotLookedAtAgain() {
    Placed order = paying.waiting(shopper);
    expiring.runAfterTheHold(order);
    paying.factsOf(order);

    expiring.runAMinuteLater();
    expiring.runAMinuteLater();

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.askedAbout(order)).isOne();
    assertThat(expiring.releasesOf(order)).isOne();
    assertThat(expiring.ranOutEventsOf(order, "order.release_expired_order")).isOne();
  }

  /** D5: every due order of a run is cancelled in it, and the run counts them. */
  @Test
  void oneRunCancelsEveryDueOrder() {
    List<Placed> orders = List.of(1, 2, 3, 4, 5).stream().map(each -> paying.waiting(shopper)).toList();

    int count = expiring.runAfterTheHold(orders.getLast());

    assertThat(count).isGreaterThanOrEqualTo(5);
    for (Placed order : orders) {
      assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
      assertThat(expiring.askedAbout(order)).isOne();
    }
  }

  /** D6: an order never looked at is taken before one that an earlier run left waiting. */
  @Test
  void anOrderNeverLookedAtComesFirst() {
    Placed waiting = paying.waiting(shopper);
    paid(paying.begin(shopper, waiting), Map.of("outcome", "authorized"));
    expiring.runAfterTheHold(waiting);
    Placed fresh = paying.waiting(shopper);
    expiring.payments.asked.clear();

    expiring.runAt(expiring.placedAt(fresh).plus(HOLD).plus(A_SECOND).plus(Duration.ofMinutes(1)));

    List<OrderId> asked = List.copyOf(expiring.payments.asked);
    assertThat(asked).contains(fresh.id(), waiting.id());
    assertThat(asked.indexOf(fresh.id())).isLessThan(asked.indexOf(waiting.id()));
  }

  // What payment finds

  /** M1, E2: an attempt whose window was closed, nothing paid: cancelled, and the shopper is told why. */
  @Test
  void anOrderWhoseWindowWasClosedIsCancelledAndTheShopperTold() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    OutgoingEmail email = new WrittenEmails(shop).of("order.payment_ran_out/" + order.id().value());
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " is cancelled");
    assertThat(email.text())
        .contains("We did not receive the payment for order " + order.number() + " within its time to pay")
        .contains("If money left your account for this order, you need to do nothing: we email you again")
        .contains("/account/orders/" + order.number())
        .doesNotContain("₹", "Galaxy", "Lucknow", "Lotus Apartments");
  }

  /** M2: paid in the last seconds, and the shop never heard: Razorpay says so, and the order is confirmed. */
  @Test
  void aPaymentThatTheShopNeverHeardOfConfirmsTheOrder() {
    Placed order = paying.waiting(shopper);
    paid(paying.begin(shopper, order));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(paying.capturesOf(order)).isOne();
    assertThat(expiring.ranOutEmailsOf(order)).isZero();
  }

  /** M3: the second attempt was paid and never reported: confirmed by it, and the first stays as it was. */
  @Test
  void aLaterAttemptThatWasPaidConfirmsTheOrder() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    paid(paying.begin(shopper, order));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CREATED");
    assertThat(paying.attemptOf(order, 2)).containsEntry("status", "CAPTURED");
  }

  /** M4: money that is only authorized makes the order wait, run after run, until Razorpay takes it. */
  @Test
  void anAuthorizedPaymentMakesTheOrderWaitUntilItIsTaken() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    String payment = paymentOf(razorpayOrder, Map.of("outcome", "authorized"));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(paying.attemptOf(order, 1))
        .containsEntry("status", "AUTHORIZED")
        .containsEntry("razorpay_payment_id", payment);
    assertThat(expiring.nextCheckOf(order)).isAfter(expiring.clock.instant());

    expiring.runAMinuteLater();

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(expiring.askedAbout(order)).isEqualTo(2);

    RazorpayStandIn.settle(payment, "captured");
    expiring.runAMinuteLater();

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /** M5: a UPI request that waits in the shopper's app makes the order wait; once it failed, the order is cancelled. */
  @Test
  void aPaymentAtWorkMakesTheOrderWaitUntilItFails() {
    Placed order = paying.waiting(shopper);
    String payment = paymentOf(paying.begin(shopper, order), Map.of("outcome", "pending"));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);

    RazorpayStandIn.settle(payment, "failed");
    expiring.runAMinuteLater();

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.ranOutEmailsOf(order)).isOne();
  }

  /** M6: a payment that failed took nothing, and the order is cancelled. */
  @Test
  void aFailedPaymentDoesNotKeepTheOrder() {
    Placed order = paying.waiting(shopper);
    paymentOf(paying.begin(shopper, order), Map.of("outcome", "failed"));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.ranOutEmailsOf(order)).isOne();
  }

  /** M7: an attempt that is captured already confirms its order, and Razorpay is not asked. */
  @Test
  void aCaptureThatIsKeptConfirmsWithoutAskingRazorpay() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report report = paid(razorpayOrder);
    // Captured as payment writes it, with the order's own listener not done yet.
    database.update(
        """
        UPDATE payment.payments SET status = 'CAPTURED', razorpay_payment_id = ?, captured_at = now()
         WHERE order_id = ? AND attempt = 1
        """,
        report.payment(),
        order.id().value());
    RazorpayStandIn.fault("GET", "/v1/orders/" + razorpayOrder + "/payments", Map.of("status", 500, "times", 1));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(RazorpayStandIn.api("GET", "/v1/orders/" + razorpayOrder + "/payments", null).status())
        .as("the fault still waits")
        .isEqualTo(500);
  }

  /** M8: a payment of another amount does not pay the order, which is cancelled; a person sees the mismatch. */
  @Test
  void aPaymentOfAnotherAmountDoesNotKeepTheOrder() {
    Placed order = paying.waiting(shopper);
    paid(paying.begin(shopper, order), Map.of("outcome", "captured", "amount", TOTAL - 1));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "MISMATCHED").containsEntry("mismatch", "AMOUNT");
  }

  /** M10: money of another amount, only authorized, does not keep the order either. */
  @Test
  void anAuthorizedPaymentOfAnotherAmountDoesNotKeepTheOrder() {
    Placed order = paying.waiting(shopper);
    paymentOf(paying.begin(shopper, order), Map.of("outcome", "authorized", "amount", TOTAL - 1));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "MISMATCHED").containsEntry("mismatch", "AMOUNT");
  }

  /** M11: a payment at work for another amount can never pay the order, which is cancelled. */
  @Test
  void aPaymentAtWorkOfAnotherAmountDoesNotKeepTheOrder() {
    Placed order = paying.waiting(shopper);
    paymentOf(paying.begin(shopper, order), Map.of("outcome", "pending", "currency", "USD"));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
  }

  /** M9: an attempt that Razorpay never created holds no money; the shopper started paying, so is told. */
  @Test
  void anAttemptThatRazorpayNeverCreatedHoldsNoMoney() {
    Placed order = paying.waiting(shopper);
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));
    assertThat(pay(shopper.browser(), order.number(), UUID.randomUUID().toString()).status()).isEqualTo(503);

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "NOT_CREATED");
    assertThat(expiring.ranOutEmailsOf(order)).isOne();
  }

  // The email

  /** E3: the listener of the email, run again, writes no second one. */
  @Test
  void theEmailIsWrittenOnce() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);
    expiring.runAfterTheHold(order);
    paying.factsOf(order);

    expiringAgain(order);

    assertThat(expiring.ranOutEmailsOf(order)).isOne();
    assertThat(expiring.releasesOf(order)).isOne();
  }

  // The stock and the sweeper

  /** S1: an order whose stock the sweeper gave back is cancelled, and its stock goes back once. */
  @Test
  void anOrderWhoseStockWentBackIsCancelled() {
    Placed order = paying.waiting(shopper);
    inventory.release(expiring.reservationOf(order));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.releasesOf(order)).isOne();
  }

  /**
   * S2, S3: paid after its stock went back: never cancelled, its stock held again for the late payment (#144), and
   * never looked at again.
   */
  @Test
  void anOrderPaidAfterItsStockWentBackIsHeldAgainAndConfirmed(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    ReservationId old = expiring.reservationOf(order);
    inventory.release(old);
    paid(razorpayOrder);

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(expiring.reservationOf(order)).as("new units").isNotEqualTo(old);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(decisionOf(order)).isEqualTo("HELD_AGAIN");
    assertThat(expiring.ranOutEmailsOf(order)).isZero();
    assertThat(Logs.withEvent(output, "captured_payment_without_order"))
        .anySatisfy(
            line -> {
              assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString());
              assertThat(line.path("why").asString()).isEqualTo("its stock was given back");
            });

    expiring.runAMinuteLater();
    expiring.runAt(expiring.clock.instant().plus(Duration.ofDays(1)));

    assertThat(expiring.askedAbout(order)).isOne();
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /** S4: a capture that comes after the cancel brings the order back, with its stock held again (#144). */
  @Test
  void aCaptureAfterTheCancelBringsTheOrderBack(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    expiring.runAfterTheHold(order);
    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);

    Report report = paid(razorpayOrder);
    realPayments.verify(new VerifyPayment(order.id(), report.payment(), report.signature()));

    assertThat(paying.factsOf(order))
        .isEqualTo(
            new Paying.Facts(
                "CONFIRMED",
                "CAPTURED",
                2,
                "COMMITTED",
                List.of(
                    "- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SYSTEM", "CANCELLED CONFIRMED SYSTEM"),
                1,
                1));
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(decisionOf(order)).isEqualTo("CAME_BACK");
    assertThat(Logs.withEvent(output, "captured_payment_without_order"))
        .anySatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString()));
    assertThat(expiring.releasesOf(order)).as("the units of the cancel went back once").isOne();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** What the shop decided for the late payment of the order (#144). */
  private String decisionOf(Placed order) {
    return database.queryForObject(
        "SELECT decision FROM orders.late_payments WHERE order_id = ?", String.class, order.id().value());
  }

  /** Both listeners of the cancel once more, as after a restart. */
  private void expiringAgain(Placed order) {
    var ranOut = new PaymentRanOut(order.id(), expiring.reservationOf(order), true);
    expiredOrders.release(ranOut);
    expiredOrders.tell(ranOut);
  }

  private static String paymentOf(String razorpayOrder, Map<String, ?> choice) {
    return RazorpayStandIn.pay(razorpayOrder, choice).required("payment").required("id").asString();
  }

  /** The units of the order's phone that nobody holds. */
  private int freeUnitsBesides(Placed order) {
    return database.queryForObject(
        """
        SELECT s.on_hand - s.reserved FROM inventory.stock s
          JOIN inventory.stock_reservation_lines l ON l.sku_id = s.sku_id
         WHERE l.reservation_id = ?
        """,
        Integer.class,
        expiring.reservationOf(order).value());
  }

  private String emailOf(Person person) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, person.id());
  }
}
