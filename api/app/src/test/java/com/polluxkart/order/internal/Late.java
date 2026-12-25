package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.People;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Payments that come late (#144), for its tests: orders placed through the checkout as the page places them, with
 * real stock of their own phone and to a real address, the window of Razorpay that their shopper opened at the
 * stand-in, the shop's own cancel when the time to pay runs out, by its real job with a moved clock, and a payment
 * that the shop hears of afterwards, as payment hears the page's report. The ids are those of
 * docs/design/test/issue-144-late-payment-capture.md.
 */
final class Late {

  /** An order that waits for its payment, and the Razorpay order of the window that its shopper opened. */
  record Open(Shopper shopper, Placed order, String razorpayOrder) {}

  /**
   * What became of one late payment, once every listener is done.
   *
   * @param decision as {@code orders.late_payments} keeps it. None when it has no row, or is not decided
   * @param refunds each refund of this attempt, as "amount status reason"
   * @param emails the email of a late payment that goes back
   */
  record Settled(@Nullable String decision, List<String> refunds, int emails) {}

  final Cancelling cancelling;
  final Expiring expiring;
  final Paying paying;
  private final PaymentApi payments;
  private final JdbcTemplate database;
  private final ApplicationContext shop;

  Late(ApplicationContext shop, People people, int port) {
    this.shop = shop;
    this.cancelling = new Cancelling(shop, people, port);
    this.paying = cancelling.paying;
    this.expiring = new Expiring(shop, people, port);
    this.payments = shop.getBean(PaymentApi.class);
    this.database = shop.getBean(JdbcTemplate.class);
  }

  /** As a new shop has them, for the next test. */
  void tidyUp() {
    cancelling.tidyUp();
  }

  /** A new shopper with an address in Lucknow. */
  Shopper shopper() {
    return cancelling.shopper();
  }

  /** An order of one phone, placed through the checkout, whose shopper opened Razorpay's window and left it open. */
  Open open(Shopper shopper) {
    Placed order = cancelling.waiting(shopper);
    return new Open(shopper, order, paying.begin(shopper.person(), order));
  }

  /** The shop's job cancels the order when its time to pay ran out, and every listener of the cancel is done. */
  void ranOut(Placed order) {
    expiring.runAfterTheHold(order);
    paying.awaitListeners();
    assertThat(statusOf(order)).isEqualTo("CANCELLED");
  }

  /** The shopper pays in the window now, and payment hears it, as it hears the page's report. */
  Report pays(Open open) {
    Report report = Paying.paid(open.razorpayOrder());
    hears(open.order(), report);
    return report;
  }

  /** Payment hears of a payment at the stand-in, and every listener is done. */
  void hears(Placed order, Report report) {
    payments.verify(new VerifyPayment(order.id(), report.payment(), report.signature()));
    paying.awaitListeners();
  }

  /** The attempt at payment of the order, counted from 1. */
  UUID attemptOf(Placed order, int attempt) {
    return cancelling.attemptOf(order, attempt);
  }

  /** The event that payment published for the capture of this attempt. */
  PaymentCaptured capturedOf(Placed order, UUID attempt) {
    return payments.taken(order.id()).stream()
        .filter(taken -> taken.payment().equals(attempt))
        .findFirst()
        .orElseThrow(() -> new AssertionError("attempt " + attempt + " is not captured"));
  }

  Settled settledOf(UUID attempt) {
    paying.awaitListeners();
    List<String> decided =
        database.queryForList(
            "SELECT decision FROM orders.late_payments WHERE payment_id = ?", String.class, attempt);
    return new Settled(
        decided.isEmpty() ? null : decided.getFirst(),
        database.queryForList(
            "SELECT amount_paise || ' ' || status || ' ' || reason FROM payment.refunds WHERE payment_id = ?"
                + " ORDER BY requested_at, id",
            String.class,
            attempt),
        emailsWith("order.late_payment/" + attempt));
  }

  /** The row of the late payment, or nothing. */
  @Nullable Map<String, Object> rowOf(UUID attempt) {
    List<Map<String, Object>> rows =
        database.queryForList("SELECT * FROM orders.late_payments WHERE payment_id = ?", attempt);
    return rows.isEmpty() ? null : rows.getFirst();
  }

  /** The units that the late payment held, as its row wrote them down. */
  @Nullable UUID unitsOf(UUID attempt) {
    Map<String, Object> row = rowOf(attempt);
    return row == null ? null : (UUID) row.get("reservation_id");
  }

  /** How many reservations inventory made with the key of the late payment's stock. */
  int reservationsOf(UUID attempt) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_reservations WHERE idempotency_key = ?",
        Integer.class,
        LatePayments.stockKeyOf(attempt));
  }

  String reservationStatusOf(UUID reservation) {
    return database.queryForObject(
        "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, reservation);
  }

  /** The units that the order holds now, as its row names them. */
  UUID reservationOf(Placed order) {
    return database.queryForObject(
        "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order.id().value());
  }

  String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  long totalOf(Placed order) {
    return database.queryForObject(
        "SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }

  /** "We have your payment", in the outbox. */
  int confirmedEmailsOf(Placed order) {
    return emailsWith("order.payment_confirmed/" + order.id().value());
  }

  OutgoingEmail confirmedEmailOf(Placed order) {
    return new WrittenEmails(shop).of("order.payment_confirmed/" + order.id().value());
  }

  OutgoingEmail lateEmailOf(UUID attempt) {
    return new WrittenEmails(shop).of("order.late_payment/" + attempt);
  }

  /**
   * Every email that names the order or one of its moves or refunds, by its kind: for "no other email". The stand-in
   * finishes a refund at once, so the email of a finished refund may come before the one that says it started.
   */
  List<String> emailKindsOf(Placed order) {
    return database.queryForList(
        """
        SELECT substring(dedupe_key from '^[a-z_.]+') FROM notification.email_outbox
         WHERE dedupe_key LIKE '%' || ? OR dedupe_key IN (
                   SELECT 'order.late_payment/' || id FROM payment.payments WHERE order_id = ?
                   UNION SELECT 'order.refund_processed/' || id FROM payment.refunds WHERE order_id = ?
                   UNION SELECT 'order.order_cancelled/' || id FROM orders.order_status_history WHERE order_id = ?)
         ORDER BY created_at, id
        """,
        String.class,
        order.id().value().toString(),
        order.id().value(),
        order.id().value(),
        order.id().value());
  }

  private int emailsWith(String key) {
    return database.queryForObject(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?", Integer.class, key);
  }
}
