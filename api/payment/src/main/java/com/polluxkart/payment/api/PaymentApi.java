package com.polluxkart.payment.api;

/**
 * What the order service may ask payment to do. payment never calls order: it is told the amount, and later tells
 * what became of the money with events (#139).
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
}
