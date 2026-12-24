package com.polluxkart.payment.internal.razorpay;

import com.polluxkart.payment.internal.PaymentGateway.ProviderEvent;
import com.polluxkart.payment.internal.PaymentGateway.ProviderEvent.Kind;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Razorpay's messages, read in Razorpay's words and told in ours (#140). Only called for a message whose signature
 * fits, so the bytes are Razorpay's; they may still be of a form that Razorpay changed, which is never an exception.
 */
final class RazorpayEvents {

  /** As Razorpay writes the id of an event. */
  private static final Pattern EVENT_ID = Pattern.compile("evt_[A-Za-z0-9]{14}");

  /** As Razorpay names an event, such as payment.captured or payment.dispute.created. */
  private static final Pattern EVENT = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

  private static final int LONGEST_EVENT = 64;

  private RazorpayEvents() {}

  static ProviderEvent read(byte[] body, @Nullable String eventId) {
    String id = eventId != null && EVENT_ID.matcher(eventId).matches() ? eventId : null;
    JsonNode message = RazorpayGateway.readQuietly(body);
    String name = message.path("event").isString() ? message.path("event").asString() : "";
    if (!message.isObject() || name.length() > LONGEST_EVENT || !EVENT.matcher(name).matches()) {
      return new ProviderEvent(id, null, Kind.UNREADABLE, null, null, null);
    }
    // A payment stands in every message about one, also in order.paid and in those of a refund.
    JsonNode payment = message.path("payload").path("payment").path("entity");
    String paymentId = textOf(payment.path("id"), RazorpayGateway.PAYMENT_ID);
    String orderId = textOf(payment.path("order_id"), RazorpayGateway.ORDER_ID);
    Kind kind =
        switch (name) {
          case "payment.authorized", "payment.captured", "order.paid" -> Kind.PAYMENT;
          case "payment.failed" -> Kind.PAYMENT_FAILED;
          case "refund.processed", "refund.failed" -> Kind.REFUND;
          default -> Kind.OTHER;
        };
    // The refund of a message about one, at payload.refund.entity (#145).
    String refundId =
        textOf(message.path("payload").path("refund").path("entity").path("id"), RazorpayGateway.REFUND_ID);
    if ((kind != Kind.OTHER && paymentId == null) || (kind == Kind.REFUND && refundId == null)) {
      return new ProviderEvent(id, name, Kind.UNREADABLE, null, orderId, null);
    }
    return new ProviderEvent(id, name, kind, paymentId, orderId, kind == Kind.REFUND ? refundId : null);
  }

  private static @Nullable String textOf(JsonNode value, Pattern form) {
    return value.isString() && form.matcher(value.asString()).matches() ? value.asString() : null;
  }
}
