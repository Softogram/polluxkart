package com.polluxkart.payment.internal;

import com.polluxkart.shared.Money;
import java.util.UUID;

/**
 * Razorpay, in our own words. Only its adapter knows Razorpay's addresses, fields and statuses, and nothing of
 * Razorpay's leaves it. Every call refuses to start while a database transaction is open, because a slow answer would
 * hold the connection and its locks for the whole wait.
 */
public interface PaymentGateway {

  /** The shop's public key, which Razorpay's window needs. Never the secret. */
  String keyId();

  /**
   * Creates Razorpay's order for exactly this amount, in rupees. Never sent twice by itself: Razorpay documents no
   * idempotency key for it, and an order that nobody pays costs nothing.
   *
   * @param receipt our attempt's id, which Razorpay keeps as the order's receipt
   * @param orderNumber our order's number, which Razorpay keeps as a note
   * @throws GatewayFailure when Razorpay did not create it, or said something that we did not ask for
   */
  ProviderOrder createOrder(Money amount, UUID receipt, String orderNumber);

  /**
   * Razorpay's order, as Razorpay said it back: checked to hold exactly the amount asked, in rupees.
   *
   * @param id such as order_Qs9vE2kXb1T0aZ
   */
  record ProviderOrder(String id, Money amount) {}
}
