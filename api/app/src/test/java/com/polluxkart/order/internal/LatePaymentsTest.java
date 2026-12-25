package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static com.polluxkart.order.internal.Cancelling.read;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Late.Open;
import com.polluxkart.order.internal.Late.Settled;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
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
 * Payments that come late, and payments that come twice (#144), one at a time: orders placed through the checkout
 * with real stock, cancelled by the shop's own job when their time ran out, or left waiting while their stock went
 * back, and paid at the stand-in of Razorpay afterwards. The ids are those of
 * docs/design/test/issue-144-late-payment-capture.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class LatePaymentsTest {

  private static final String PLACED = "- PENDING_PAYMENT SHOPPER";
  private static final String RAN_OUT = "PENDING_PAYMENT CANCELLED SYSTEM";
  private static final String PAID = "PENDING_PAYMENT CONFIRMED SYSTEM";
  private static final String CAME_BACK = "CANCELLED CONFIRMED SYSTEM";
  private static final String CONFIRMED_AGAIN =
      "It reached us after the time to pay ran out, so we had cancelled the order; it is confirmed again now.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InventoryApi inventory;
  @Autowired private StatusHistory history;
  @Autowired private LatePayments latePayments;

  private Late late;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperInLucknowAndAJobThatTookWhatOthersLeft() {
    late = new Late(shop, people, port);
    cancelling = late.cancelling;
    shopper = late.shopper();
    late.expiring.takeWhatOthersLeft();
  }

  @AfterEach
  void asANewShopHasIt() {
    late.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  // A payment that is kept

  /** K1: the shop cancelled the order when its time ran out; its payment comes, and the order comes back on new stock. */
  @Test
  void aPaymentAfterTheShopsCancelBringsTheOrderBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    UUID old = late.reservationOf(order);
    late.ranOut(order);
    int free = cancelling.free();
    int held = cancelling.held();

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(new Facts("CONFIRMED", "CAPTURED", "COMMITTED", List.of(PLACED, RAN_OUT, CAME_BACK), List.of(), 0));
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.reservationOf(order)).isNotEqualTo(old).isEqualTo(late.unitsOf(attempt));
    assertThat(late.reservationStatusOf(old)).isEqualTo("RELEASED");
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(cancelling.free()).as("one unit held again").isEqualTo(free - 1);
    assertThat(cancelling.held()).isEqualTo(held + 1);
    assertThat(history.moveWith(order.id(), LatePayments.moveKeyOf(attempt)))
        .hasValueSatisfying(move -> assertThat(move.by()).isEqualTo(Mover.shop()));
    assertThat(late.confirmedEmailsOf(order)).isOne();
    OutgoingEmail email = late.confirmedEmailOf(order);
    assertThat(email.subject()).isEqualTo("We have your payment for order " + order.number());
    assertThat(email.text()).contains(CONFIRMED_AGAIN, "Until we pack it, you can cancel it on its page.");
    assertThat(late.emailKindsOf(order)).containsExactly("order.payment_ran_out", "order.payment_confirmed");
    JsonNode page = read(shopper, order);
    assertThat(page.required("status").asString()).isEqualTo("CONFIRMED");
    assertThat(page.required("paymentStatus").asString()).isEqualTo("CAPTURED");
  }

  /**
   * K1b (#153): the listeners of a person's cancel leave the shop's own cancel alone, also when its event comes only
   * after a late payment brought the order back. Otherwise they would give back the new units of a confirmed order,
   * refund the payment that it keeps, and tell the shopper it is cancelled.
   */
  @Test
  void theShopsCancelThatCameBackKeepsItsStockAndItsMoney() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    late.pays(open);
    Facts cameBack = cancelling.factsOf(order);
    int free = cancelling.free();
    List<String> emails = late.emailKindsOf(order);

    UUID move = cancelling.cancelOf(order);
    Instant at =
        database.queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
            .toInstant();
    OrderCancelled ranOut =
        new OrderCancelled(order.id(), order.number(), order.shopper(), at, "PENDING_PAYMENT", move, "SYSTEM");
    CancelledOrders listeners =
        new CancelledOrders(
            shop.getBean(OrderBook.class),
            shop.getBean(LatePaymentBook.class),
            inventory,
            shop.getBean(PaymentApi.class),
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class));
    listeners.release(ranOut);
    listeners.refund(ranOut);
    listeners.tell(ranOut);

    assertThat(cancelling.factsOf(order)).isEqualTo(cameBack);
    assertThat(cameBack.status()).isEqualTo("CONFIRMED");
    assertThat(cameBack.refunds()).isEmpty();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(late.emailKindsOf(order)).isEqualTo(emails).doesNotContain("order.order_cancelled");
  }

  /** K2: the sweeper gave the stock back while the order waited; the payment holds it again, as any payment would. */
  @Test
  void aPaymentAfterTheStockWentBackHoldsItAgain() {
    Open open = late.open(shopper);
    Placed order = open.order();
    UUID old = late.reservationOf(order);
    inventory.release(new ReservationId(old));
    int free = cancelling.free();

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(new Facts("CONFIRMED", "CAPTURED", "COMMITTED", List.of(PLACED, PAID), List.of(), 0));
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("HELD_AGAIN", List.of(), 0));
    assertThat(late.reservationOf(order)).isNotEqualTo(old).isEqualTo(late.unitsOf(attempt));
    assertThat(cancelling.free()).isEqualTo(free - 1);
    assertThat(late.confirmedEmailsOf(order)).isOne();
    assertThat(late.confirmedEmailOf(order).text()).doesNotContain("time to pay");

    // The expiry job leaves the confirmed order alone afterwards.
    late.expiring.runAfterTheHold(order);
    late.expiring.runAMinuteLater();

    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(late.emailKindsOf(order)).containsExactly("order.payment_confirmed");
  }

  /** K3: K1, heard by Razorpay's message instead of the page's report. */
  @Test
  void aLatePaymentHeardByRazorpaysMessageBringsTheOrderBackToo() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    Report report = Paying.paid(open.razorpayOrder());

    Messages messages = new Messages(port, database);
    assertThat(messages.post(Messages.of(report.payment(), "payment.captured")).status()).isEqualTo(200);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CONFIRMED");
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.confirmedEmailsOf(order)).isOne();
  }

  /** K4: a revived order is cancelled by its shopper: its new units go back, and its payment is refunded once. */
  @Test
  void aRevivedOrderThatItsShopperCancelsGivesEverythingBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    late.pays(open);
    UUID units = late.reservationOf(order);
    int free = cancelling.free();

    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    long total = late.totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of(PLACED, RAN_OUT, CAME_BACK, "CONFIRMED CANCELLED SHOPPER"),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(late.reservationOf(order)).isEqualTo(units);
    assertThat(cancelling.free()).isEqualTo(free + 1);
  }

  // A payment that goes back

  /** B1: the shop cancelled the order when its time ran out, and nothing is left when the payment comes. */
  @Test
  void aLatePaymentWithNoStockLeftGoesBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    cancelling.leaveFree(0);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of(PLACED, RAN_OUT),
                List.of(total + " PROCESSED PAID_LATE"),
                0));
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("OUT_OF_STOCK", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(late.unitsOf(attempt)).as("nothing was held").isNull();
    assertThat(late.reservationsOf(attempt)).isZero();
    assertThat(cancelling.free()).isZero();
    assertThat(RazorpayStandIn.refunds(paymentOf(order, attempt))).hasSize(1);
    OutgoingEmail email = late.lateEmailOf(attempt);
    assertThat(email.to().value())
        .isEqualTo(
            database.queryForObject(
                "SELECT email FROM identity.users WHERE id = ?", String.class, shopper.person().id()));
    assertThat(email.subject()).isEqualTo("Your payment for order " + order.number() + " goes back to you");
    assertThat(email.text())
        .contains(
            "Your payment for order "
                + order.number()
                + " reached us after its time to pay ran out, and by then its items were no longer in stock,"
                + " so the order is cancelled.")
        .contains("/account/orders/" + order.number());
    assertThat(late.emailKindsOf(order))
        .containsExactlyInAnyOrder("order.payment_ran_out", "order.late_payment", "order.refund_processed");
    assertThat(late.confirmedEmailsOf(order)).isZero();
  }

  /** B2: the sweeper gave the stock back while the order waited, and nothing is left: the shop cancels it. */
  @Test
  void aWaitingOrderWithNoStockLeftIsCancelledAndItsPaymentGoesBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    inventory.release(new ReservationId(late.reservationOf(order)));
    cancelling.leaveFree(0);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of(PLACED, RAN_OUT),
                List.of(total + " PROCESSED PAID_LATE"),
                0));
    assertThat(late.expiring.noteOfTheCancel(order)).isEqualTo(LatePayments.NO_STOCK_LEFT);
    assertThat(late.settledOf(attempt).decision()).isEqualTo("OUT_OF_STOCK");
    assertThat(late.emailKindsOf(order)).containsExactlyInAnyOrder("order.late_payment", "order.refund_processed");
  }

  /** B3: the shop cancelled an order with a coupon when its time ran out: never brought back, though stock is left. */
  @Test
  void aLatePaymentOfAnOrderWhoseCouponWentBackGoesBack() {
    Placed order = cancelling.waitingWithCoupon(shopper);
    Open open = new Open(shopper, order, cancelling.paying.begin(shopper.person(), order));
    late.ranOut(order);
    int free = cancelling.free();

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("COUPON_GIVEN_BACK", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.reservationsOf(attempt)).isZero();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(late.lateEmailOf(attempt).text()).contains("which also gave its coupon back.");
  }

  /** B4: the shopper cancelled the waiting order before the shop heard of the payment. */
  @Test
  void aPaymentAfterTheShoppersCancelGoesBack() {
    Open open = late.open(shopper);
    Placed order = open.order();
    Report report = Paying.paid(open.razorpayOrder());
    assertCancelled(cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()), order);
    cancelling.factsOf(order);
    int free = cancelling.free();

    late.hears(order, report);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("CANCELLED_FIRST", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CANCELLED");
    assertThat(cancelling.factsOf(order).payment()).isEqualTo("REFUNDED");
    assertThat(cancelling.refundKeysOf(order)).containsExactly(LatePayments.refundKeyOf(attempt));
    assertThat(late.reservationsOf(attempt)).isZero();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(late.lateEmailOf(attempt).text())
        .contains("Your payment for order " + order.number() + " reached us after the order was cancelled.");
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
  }

  /**
   * B5: an admin cancelled the order, which another attempt had paid: a late payment of the first attempt goes back
   * too, and the cancel gave back the paid attempt's money, once (#153).
   */
  @Test
  void aPaymentAfterAnAdminsCancelGoesBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Report paid = Paying.paid(second);
    Paying.assertPaid(Paying.check(shopper.person(), order, paid));
    cancelling.factsOf(order);
    cancelling.adminCancels(order, OrderStatus.CONFIRMED, CancelReason.SHOPPER_ASKED);
    cancelling.factsOf(order);
    int free = cancelling.free();

    Report report = Paying.paid(first);
    late.hears(order, report);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("CANCELLED_FIRST", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.reservationsOf(attempt)).isZero();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
    assertThat(RazorpayStandIn.refunds(paid.payment())).as("the paid attempt, by the admin's cancel").hasSize(1);
  }

  /** B6: a capture of another amount than the order's total is never kept and never refunded here. */
  @Test
  void aCaptureOfAnotherAmountChangesNothing(CapturedOutput output) {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    Facts before = cancelling.factsOf(order);
    UUID attempt = UUID.randomUUID();

    latePayments.settle(new PaymentCaptured(order.id(), attempt, new Money(100L), Instant.now()));

    assertThat(cancelling.factsOf(order)).isEqualTo(before);
    assertThat(late.rowOf(attempt)).isNull();
    assertThat(Logs.withEvent(output, "late_payment_does_not_fit"))
        .anySatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString()));
  }

  /** B7: the capture that confirmed the order, handed to late payments again, changes nothing and refunds nothing. */
  @Test
  void theCaptureThatConfirmedTheOrderIsNeverRefunded() {
    Cancelling.Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    Facts before = cancelling.factsOf(order);

    latePayments.settle(late.capturedOf(order, paid.attempt()));

    assertThat(cancelling.factsOf(order)).isEqualTo(before);
    assertThat(late.rowOf(paid.attempt())).isNull();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
  }

  // A payment that comes twice

  /** T1: two tabs paid two attempts: the first confirms the order, the second goes back, and the order stays paid. */
  @Test
  void aSecondPaymentOfAPaidOrderGoesBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Paying.assertPaid(Paying.check(shopper.person(), order, Paying.paid(second)));
    cancelling.factsOf(order);

    Report again = Paying.paid(first);
    late.hears(order, again);

    UUID attempt = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(new Facts("CONFIRMED", "CAPTURED", "COMMITTED", List.of(PLACED, PAID), List.of(total + " PROCESSED PAID_TWICE"), 0));
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("PAID_ALREADY", List.of(total + " PROCESSED PAID_TWICE"), 1));
    assertThat(late.settledOf(late.attemptOf(order, 2))).isEqualTo(new Settled(null, List.of(), 0));
    assertThat(RazorpayStandIn.refunds(again.payment())).hasSize(1);
    assertThat(late.lateEmailOf(attempt).text())
        .contains(
            "We received two payments for order "
                + order.number()
                + ". The order is paid, and the second payment goes back to you.");
    assertThat(late.emailKindsOf(order))
        .containsExactlyInAnyOrder("order.payment_confirmed", "order.late_payment", "order.refund_processed");
  }

  /** T2: the order was packed before the second payment: it stays packed. */
  @Test
  void aSecondPaymentOfAPackedOrderGoesBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Paying.assertPaid(Paying.check(shopper.person(), order, Paying.paid(second)));
    cancelling.factsOf(order);
    cancelling.pack(order);

    late.hears(order, Paying.paid(first));

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt).decision()).isEqualTo("PAID_ALREADY");
    assertThat(cancelling.factsOf(order).status()).isEqualTo("PACKED");
    assertThat(cancelling.factsOf(order).payment()).isEqualTo("CAPTURED");
  }

  /** T3: an order that one late payment brought back, and a late payment of another attempt: it goes back. */
  @Test
  void aSecondLatePaymentOfARevivedOrderGoesBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    late.ranOut(order);
    int free = cancelling.free();

    late.hears(order, Paying.paid(second));
    Facts revived = cancelling.factsOf(order);
    late.hears(order, Paying.paid(first));

    assertThat(late.settledOf(late.attemptOf(order, 2)).decision()).isEqualTo("CAME_BACK");
    UUID again = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(late.settledOf(again))
        .isEqualTo(new Settled("PAID_ALREADY", List.of(total + " PROCESSED PAID_TWICE"), 1));
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                revived.status(),
                revived.payment(),
                revived.stock(),
                revived.moves(),
                List.of(total + " PROCESSED PAID_TWICE"),
                0));
    assertThat(late.reservationsOf(again)).isZero();
    assertThat(cancelling.free()).as("one unit, once").isEqualTo(free - 1);
  }

  /**
   * T3b: the one order with two cancels, the shop's and then its shopper's, after a late payment brought it back. A late
   * payment of another attempt goes back as cancelled first, and holds nothing.
   */
  @Test
  void aLatePaymentAfterTheShopperCancelledARevivedOrderGoesBack() {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    late.ranOut(order);
    late.hears(order, Paying.paid(second));
    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);
    late.paying.awaitListeners();
    Facts cancelled = cancelling.factsOf(order);
    int free = cancelling.free();

    late.hears(order, Paying.paid(first));

    UUID again = late.attemptOf(order, 1);
    long total = late.totalOf(order);
    assertThat(late.settledOf(again))
        .isEqualTo(new Settled("CANCELLED_FIRST", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(cancelling.factsOf(order).moves()).isEqualTo(cancelled.moves());
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CANCELLED");
    assertThat(late.reservationsOf(again)).isZero();
    assertThat(cancelling.free()).isEqualTo(free);
  }

  private String paymentOf(Placed order, UUID attempt) {
    return database.queryForObject(
        "SELECT razorpay_payment_id FROM payment.payments WHERE id = ? AND order_id = ?",
        String.class,
        attempt,
        order.id().value());
  }
}
