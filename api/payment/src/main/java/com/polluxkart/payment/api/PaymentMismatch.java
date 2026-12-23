package com.polluxkart.payment.api;

import java.time.Instant;
import java.util.Objects;

/**
 * A payment that was not what the shop asked for.
 *
 * @param paise what Razorpay said that it took, in the smallest unit of its currency
 * @param currency as Razorpay named it, such as USD
 */
public record PaymentMismatch(Kind kind, long paise, String currency, Instant at) {

  /** What was not as asked. */
  public enum Kind {
    /** It pays another Razorpay order. */
    ORDER,
    AMOUNT,
    CURRENCY,
    /** The money went back to the shopper before the shop heard of it. */
    REFUNDED
  }

  public PaymentMismatch {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(at, "at");
  }
}
