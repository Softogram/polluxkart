package com.polluxkart.payment.internal.razorpay;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.payment.internal.PaymentGateway.ProviderEvent;
import com.polluxkart.payment.internal.PaymentGateway.ProviderEvent.Kind;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Razorpay's messages read in our words (#140), in the form that Razorpay documents at
 * https://razorpay.com/docs/webhooks/payloads/payments/. The ids are made up. The ids of the cases are those of the test
 * plan, docs/design/test/issue-140-razorpay-webhooks.md.
 */
class RazorpayEventsTest {

  private static final String EVENT_ID = "evt_Qs9vE2kXb1T0aZ";
  private static final String PAYMENT = "pay_DESlfW9H8K9uqM";
  private static final String ORDER = "order_DESlLckIVRkHWj";
  private static final String REFUND = "rfnd_FP8QHiV938haTz";

  /** R1: the four that the shop acts on, with their payment and its Razorpay order. */
  @ParameterizedTest
  @CsvSource({
    "payment.authorized, PAYMENT",
    "payment.captured,   PAYMENT",
    "order.paid,         PAYMENT",
    "payment.failed,     PAYMENT_FAILED"
  })
  void theFourThatTheShopActsOn(String event, Kind kind) {
    ProviderEvent read = read(message(event, payment(PAYMENT, "\"" + ORDER + "\"")), EVENT_ID);

    assertThat(read).isEqualTo(new ProviderEvent(EVENT_ID, event, kind, PAYMENT, ORDER, null));
  }

  /** R1: order.paid holds the order too, and the payment stands where it stands in the others. */
  @Test
  void anOrderThatWasPaidNamesItsPayment() {
    String body =
        """
        {"entity":"event","account_id":"acc_BFQ7uQEaa7j2z7","event":"order.paid","contains":["payment","order"],\
        "payload":{"payment":{"entity":%s},"order":{"entity":{"id":"%s","entity":"order","amount":2999900,\
        "amount_paid":2999900,"status":"paid"}}},"created_at":1567674606}"""
            .formatted(payment(PAYMENT, "\"" + ORDER + "\""), ORDER);

    assertThat(read(body, EVENT_ID)).isEqualTo(new ProviderEvent(EVENT_ID, "order.paid", Kind.PAYMENT, PAYMENT, ORDER, null));
  }

  /** R2: kept with its name, and nothing else. */
  @ParameterizedTest
  @ValueSource(strings = {"settlement.processed", "payment.dispute.created"})
  void anotherEventIsOnlyKept(String event) {
    ProviderEvent read = read(message(event, payment(PAYMENT, "\"" + ORDER + "\"")), EVENT_ID);

    assertThat(read.kind()).isEqualTo(Kind.OTHER);
    assertThat(read.name()).isEqualTo(event);
    assertThat(read.eventId()).isEqualTo(EVENT_ID);
  }

  /** E1 of #145: a refund that was processed or failed, with its payment and that payment's Razorpay order. */
  @ParameterizedTest
  @ValueSource(strings = {"refund.processed", "refund.failed"})
  void aRefundThatEnded(String event) {
    ProviderEvent read = read(refundMessage(event, refund("\"" + REFUND + "\"")), EVENT_ID);

    assertThat(read).isEqualTo(new ProviderEvent(EVENT_ID, event, Kind.REFUND, PAYMENT, ORDER, REFUND));
  }

  /** E2 of #145: a message of a refund that names none, or one of another form. */
  @ParameterizedTest
  @ValueSource(strings = {"null", "42", "\"rfnd_short\"", "\"rfnd_FP8QHiV938haT-\"", "\"pay_FP8QHiV938haTz\""})
  void aRefundMessageWithoutARefundIsUnreadable(String id) {
    ProviderEvent read = read(refundMessage("refund.processed", refund(id)), EVENT_ID);

    assertThat(read.kind()).isEqualTo(Kind.UNREADABLE);
    assertThat(read.razorpayRefundId()).isNull();
  }

  /** E3 of #145: a refund that only began, or whose speed changed, is kept and nothing else. */
  @ParameterizedTest
  @ValueSource(strings = {"refund.created", "refund.speed_changed"})
  void aRefundThatDidNotEndIsOnlyKept(String event) {
    ProviderEvent read = read(refundMessage(event, refund("\"" + REFUND + "\"")), EVENT_ID);

    assertThat(read.kind()).isEqualTo(Kind.OTHER);
    assertThat(read.razorpayRefundId()).isNull();
  }

  /** R3: a payment without a Razorpay order, such as of a payment link, is a payment of nobody's attempt. */
  @Test
  void aPaymentWithoutAnOrderNamesNoOrder() {
    ProviderEvent read = read(message("payment.captured", payment(PAYMENT, "null")), EVENT_ID);

    assertThat(read).isEqualTo(new ProviderEvent(EVENT_ID, "payment.captured", Kind.PAYMENT, PAYMENT, null, null));
  }

  /** R4: signed, but not what Razorpay documents. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not json",
        "<html>gateway timeout</html>",
        "[1,2,3]",
        "\"payment.captured\"",
        "null",
        "{}",
        "{\"event\":null}",
        "{\"event\":42}",
        "{\"event\":\"Payment Captured\"}",
        "{\"event\":\"payment\"}",
        "{\"event\":\"payment.captured\"}",
        "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_tooShort\"}}}}",
        "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":42}}}}",
        "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_DESlfW9H8K9uq-\"}}}}"
      })
  void whatRazorpayDoesNotSendIsUnreadable(String body) {
    ProviderEvent read = read(body, EVENT_ID);

    assertThat(read.kind()).isEqualTo(Kind.UNREADABLE);
    assertThat(read.razorpayPaymentId()).isNull();
  }

  /** R4: an event's name is never longer than the table takes. */
  @Test
  void aVeryLongNameIsUnreadable() {
    String name = "payment." + "a".repeat(60);

    assertThat(read(message(name, payment(PAYMENT, "\"" + ORDER + "\"")), EVENT_ID).kind()).isEqualTo(Kind.UNREADABLE);
  }

  /** R4: an order id of another form is no order. */
  @Test
  void anOrderOfAnotherFormIsNoOrder() {
    ProviderEvent read = read(message("payment.captured", payment(PAYMENT, "\"order_short\"")), EVENT_ID);

    assertThat(read.razorpayOrderId()).isNull();
    assertThat(read.razorpayPaymentId()).isEqualTo(PAYMENT);
  }

  /** The event id stands in a header, which anybody on the way could change: only Razorpay's form counts. */
  @ParameterizedTest
  @ValueSource(strings = {"", "evt_", "evt_Qs9vE2kXb1T0a", "evt_Qs9vE2kXb1T0aZ1", "evt_Qs9vE2kXb1T0a-", "pay_Qs9vE2kXb1T0aZ"})
  void anEventIdOfAnotherFormIsNone(String eventId) {
    ProviderEvent read = read(message("payment.captured", payment(PAYMENT, "\"" + ORDER + "\"")), eventId);

    assertThat(read.eventId()).isNull();
    assertThat(read.kind()).isEqualTo(Kind.PAYMENT);
  }

  @Test
  void noEventIdIsNone() {
    assertThat(read(message("payment.captured", payment(PAYMENT, "\"" + ORDER + "\"")), null).eventId()).isNull();
  }

  private static ProviderEvent read(String body, String eventId) {
    return RazorpayEvents.read(body.getBytes(StandardCharsets.UTF_8), eventId);
  }

  /** A message as Razorpay writes one about a payment. */
  private static String message(String event, String payment) {
    return """
        {"entity":"event","account_id":"acc_BFQ7uQEaa7j2z7","event":"%s","contains":["payment"],\
        "payload":{"payment":{"entity":%s}},"created_at":1567674606}"""
        .formatted(event, payment);
  }

  /**
   * A message as Razorpay writes one about a refund, at https://razorpay.com/docs/webhooks/payloads/refunds/: the
   * refund first, then its payment.
   */
  private static String refundMessage(String event, String refund) {
    return """
        {"entity":"event","account_id":"acc_BFQ7uQEaa7j2z7","event":"%s","contains":["refund","payment"],\
        "payload":{"refund":{"entity":%s},"payment":{"entity":%s}},"created_at":1567674606}"""
        .formatted(event, refund, payment(PAYMENT, "\"" + ORDER + "\""));
  }

  /** @param id with its quotes, or another value */
  private static String refund(String id) {
    return """
        {"id":%s,"entity":"refund","amount":500100,"currency":"INR","payment_id":"%s","notes":[],\
        "receipt":"0193f6c2-7a1e-7c3b-9d51-2e8f0a4b6c7d","acquirer_data":{"arn":null},"created_at":1567674606,\
        "batch_id":null,"status":"processed","speed_processed":"normal","speed_requested":"normal"}"""
        .formatted(id, PAYMENT);
  }

  /** @param order with its quotes, or null */
  private static String payment(String id, String order) {
    return """
        {"id":"%s","entity":"payment","amount":2999900,"currency":"INR","status":"captured","order_id":%s,\
        "method":"upi","captured":true,"email":"gaurav.kumar@example.com","contact":"+919876543210",\
        "vpa":"gaurav.kumar@exampleupi","created_at":1567674599}"""
        .formatted(id, order);
  }
}
