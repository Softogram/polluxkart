package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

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

  /**
   * The attempts of an order whose money Razorpay took, the oldest first, as {@link PaymentCaptured} names them
   * (#145): what a caller may give back. One query, and Razorpay is asked nothing. Empty for an order that was not paid.
   */
  List<PaymentCaptured> taken(OrderId order);

  /**
   * Gives back money of one captured attempt through Razorpay, as a normal refund (#145). The refund is written down
   * first, under a hold of its attempt, so the refunds of an attempt never add up to more than was captured, and the
   * same key never makes a second one. Razorpay is then asked once, with no transaction open, and only by the request
   * that wrote it. Asked again, or by ten at once, it answers the refund as it stands and asks Razorpay nothing.
   *
   * <p>Whatever Razorpay does, also no answer, the shop finishes the refund by itself (the job {@code
   * refund_reconciliation} and Razorpay's messages), so a caller that got {@link RefundOutcome#ASKED} never needs to
   * ask again. Every refusal is an outcome, and never an exception.
   *
   * @throws IllegalStateException when a transaction is open
   */
  RefundAnswer refund(RefundPayment command);
}
