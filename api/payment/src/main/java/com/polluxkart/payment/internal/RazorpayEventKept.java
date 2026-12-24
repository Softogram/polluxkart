package com.polluxkart.payment.internal;

import java.util.UUID;

/**
 * A message of Razorpay's that names a payment of a Razorpay order was kept, and waits for its listener (#140). It is
 * published in the transaction that keeps the row, so it is there exactly when the row is. Public only so that a test
 * can hand it to the listener once more, as {@code EventRetry} does.
 *
 * @param event the row of {@code payment.payment_events}
 */
public record RazorpayEventKept(UUID event) {}
