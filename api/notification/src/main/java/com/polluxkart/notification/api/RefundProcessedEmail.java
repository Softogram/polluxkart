package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * Tells a shopper that Razorpay sent money of an order back to them (#145). One email for each refund. It names the
 * amount and the order, and nothing else of it: the order's page has the rest.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 * @param amount what this refund gave back
 */
public record RefundProcessedEmail(String number, String page, Money amount) {

  public RefundProcessedEmail {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(page, "page");
    Objects.requireNonNull(amount, "amount");
  }
}
