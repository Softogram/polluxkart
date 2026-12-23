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

  /**
   * Whether Razorpay signed the report that this payment paid this order of its own. Asks nobody.
   *
   * @param razorpayOrderId the one that the shop stored, never one that a browser sent
   * @param signature as the browser sent it
   */
  boolean genuine(String razorpayOrderId, String razorpayPaymentId, String signature);

  /**
   * What Razorpay knows about a payment. It only reads, so it is asked again, at most twice more, when the connection
   * failed or Razorpay was busy.
   *
   * @param razorpayPaymentId such as pay_IH4NVgf4Dreq1l
   * @throws GatewayFailure when Razorpay did not say, or said something that this shop does not understand
   */
  ProviderPayment fetchPayment(String razorpayPaymentId);

  /**
   * A payment, as Razorpay said it, with nothing compared yet.
   *
   * @param razorpayOrderId which of Razorpay's orders it pays
   * @param paise in the smallest unit of the currency
   * @param currency such as INR
   */
  record ProviderPayment(String id, String razorpayOrderId, long paise, String currency, State state) {

    /** Where the money is. */
    public enum State {
      /** Not with the shop: the payment is at work, only authorized, or it failed. */
      NOT_CAPTURED,
      CAPTURED,
      /** It was taken, and all of it went back. */
      REFUNDED
    }
  }
}
