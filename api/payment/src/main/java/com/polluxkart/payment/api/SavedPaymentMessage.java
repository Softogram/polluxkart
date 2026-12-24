package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One of Razorpay's messages about an attempt to pay an order (#140), as Razorpay sent it. It can hold what the shopper
 * gave Razorpay, such as an email address, a phone number or a UPI address.
 *
 * @param attempt counts the attempts of the order from 1
 * @param event Razorpay's name of it, such as payment.captured
 * @param body the message, exactly as it came
 */
public record SavedPaymentMessage(
    OrderId order, int attempt, @Nullable String event, Instant receivedAt, String body) {

  public SavedPaymentMessage {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(receivedAt, "receivedAt");
    Objects.requireNonNull(body, "body");
  }
}
