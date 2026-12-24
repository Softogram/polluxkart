package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Orders whose money goes back, for the tests of refunds (#145): an order that a shopper paid in Razorpay's window at
 * the stand-in, which an admin then cancels, and the refund that a caller asks payment for. The ids are those of
 * docs/design/test/issue-145-refunds.md.
 *
 * <p>An admin cancels, and not the shopper, because a shopper's cancel asks for its refunds itself (#137), and these
 * tests ask for each refund themselves. An admin's cancel asks for none until #153, which then changes this.
 */
final class Refunding {

  /** A paid order, with the attempt whose money Razorpay took and that payment at Razorpay. */
  record Paid(Placed order, UUID attempt, String razorpayPayment) {}

  /** Everything of an order that a refund could change, once every listener is done. */
  record Facts(String status, String payment, List<String> refunds, int emails) {}

  /** An admin who cancels orders here. Nothing reads their account. */
  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000145"));

  final Paying paying;
  private final PaymentApi payments;
  private final OrderStates states;
  private final JdbcTemplate database;
  /** Whose orders these are. */
  final Person shopper;

  Refunding(ApplicationContext shop, People people, int port) {
    this.paying = new Paying(shop, people, port);
    this.payments = shop.getBean(PaymentApi.class);
    this.states = shop.getBean(OrderStates.class);
    this.database = shop.getBean(JdbcTemplate.class);
    this.shopper = people.shopper(port);
  }

  /** An order that the shopper paid at the stand-in, and the shop confirmed. */
  Paid paid() {
    return paid(Map.of("outcome", "captured"));
  }

  Paid paid(Map<String, ?> choice) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report report = Paying.paid(razorpayOrder, choice);
    Paying.assertPaid(Paying.check(shopper, order, report));
    List<PaymentCaptured> taken = payments.taken(order.id());
    assertThat(taken).hasSize(1);
    return new Paid(order, taken.getFirst().payment(), report.payment());
  }

  /** The same, which an admin then cancelled. */
  Paid cancelled() {
    Paid paid = paid();
    cancel(paid.order());
    return paid;
  }

  void cancel(Placed order) {
    states.move(
        new Move(
            order.id(),
            OrderStatus.CONFIRMED,
            OrderStatus.CANCELLED,
            Mover.admin(ADMIN),
            "The shopper asked us to.",
            UUID.randomUUID()));
  }

  /** The caller asks for all of it back. */
  RefundAnswer refundAll(Paid paid, UUID key) {
    return refund(paid, Paying.TOTAL, key);
  }

  RefundAnswer refund(Paid paid, long paise, UUID key) {
    return payments.refund(
        new RefundPayment(paid.order().id(), paid.attempt(), new Money(paise), RefundReason.CANCELLED, key));
  }

  Facts factsOf(Paid paid) {
    paying.awaitListeners();
    UUID order = paid.order().id().value();
    Map<String, Object> row = database.queryForMap("SELECT status, payment_status FROM orders.orders WHERE id = ?", order);
    return new Facts(
        (String) row.get("status"),
        (String) row.get("payment_status"),
        database.queryForList(
            "SELECT amount_paise || ' ' || status FROM payment.refunds WHERE order_id = ? ORDER BY requested_at, id",
            String.class,
            order),
        database.queryForObject(
            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key LIKE 'order.refund_processed/%' AND"
                + " dedupe_key IN (SELECT 'order.refund_processed/' || id FROM payment.refunds WHERE order_id = ?)",
            Integer.class,
            order));
  }

  /** How often payment published that a refund of the order was written or processed, as order's listener got it. */
  int published(String listener, Paid paid) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        Integer.class,
        listener,
        "%" + paid.order().id().value() + "%");
  }
}
