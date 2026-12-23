package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;
import java.util.Objects;

/**
 * What Razorpay's window reported to the shopper's browser, which proves nothing until it is checked. The window also
 * names a Razorpay order. It is not here, because the shop checks against the one that it stored.
 *
 * @param order the shopper's own order, which the caller has checked
 * @param razorpayPaymentId such as pay_IH4NVgf4Dreq1l
 * @param razorpaySignature 64 hexadecimal digits
 */
public record VerifyPayment(OrderId order, String razorpayPaymentId, String razorpaySignature) {

  public VerifyPayment {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(razorpayPaymentId, "razorpayPaymentId");
    Objects.requireNonNull(razorpaySignature, "razorpaySignature");
  }
}
