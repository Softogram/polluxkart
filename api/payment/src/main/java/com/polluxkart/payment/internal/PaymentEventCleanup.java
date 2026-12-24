package com.polluxkart.payment.internal;

import com.polluxkart.payment.internal.persistence.PaymentEvents;
import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Deletes Razorpay's messages after 90 days (#140), because they can hold the shopper's email address, phone number
 * and UPI address. What matters of a payment for longer stays on its attempt. The database refuses to delete a
 * younger one, so a change of this number needs a change of its rule {@code payment_events_forget_late} too.
 */
@Component
class PaymentEventCleanup implements Job {

  /** The time that the owner chose for logs (2026-12-22). How long is asked on #140. */
  static final int KEPT_DAYS = 90;

  private final PaymentEvents events;

  PaymentEventCleanup(PaymentEvents events) {
    this.events = events;
  }

  @Override
  public String name() {
    return "payment_event_cleanup";
  }

  @Override
  public Duration every() {
    return Duration.ofDays(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(10);
  }

  @Override
  public int run() {
    return events.forgetOlderThan(KEPT_DAYS);
  }
}
