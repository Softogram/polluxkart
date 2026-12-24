package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;

/**
 * What the order service may ask payment to do. payment never calls order: it is told the amount, and later tells
 * what became of the money with {@link PaymentCaptured} (#139).
 */
public interface PaymentApi {

  /** The most attempts that one order may have, so that nobody can make the shop ask Razorpay without end. */
  int MOST_ATTEMPTS = 10;

  /**
   * Starts an attempt to take the money of an order: a row of its own, then a Razorpay order for exactly that amount,
   * asked with no transaction open. Asked again with the same key, it starts nothing and answers as before.
   *
   * <p>Razorpay that fails is an outcome, {@link StartOutcome#NOT_CREATED}, and never an exception: the attempt is
   * closed, and a new key may start the next one.
   */
  StartedPayment start(StartPayment command);

  /**
   * Whether a new key would start the order's next attempt now, by the same rule as {@link #start}, without starting
   * one (#141). It writes nothing, and asks Razorpay nothing.
   */
  NextAttempt nextAttempt(OrderId order);

  /**
   * Checks what Razorpay's window reported about a payment of this order: the signature first, against the Razorpay
   * orders that payment stored, then the payment itself, which Razorpay is asked for with no transaction open. Sent
   * again, or by ten at once, it takes the money into account once and publishes {@link PaymentCaptured} once.
   *
   * <p>Every failure is an outcome, and never an exception.
   */
  VerifiedPayment verify(VerifyPayment command);

  /**
   * What became of the money of an order whose time to pay is over (#142). Razorpay is asked, with no transaction
   * open, for every payment of each attempt that has a Razorpay order, so also for a payment that the shop never heard
   * of. What Razorpay says is written as {@link #verify} writes it: a capture of exactly the amount is taken once and
   * publishes {@link PaymentCaptured} once, and a payment of another amount is a mismatch.
   *
   * <p>Razorpay that fails is an outcome, {@link MoneyOutcome#UNKNOWN}, and never an exception.
   */
  MoneyOfOrder moneyOf(OrderId order);
}
