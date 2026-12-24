package com.polluxkart.payment.internal;

import com.polluxkart.shared.Money;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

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
   * Whether Razorpay signed exactly these bytes with the webhook secret (#140). Asks nobody, and reads nothing of the
   * message: that comes after.
   *
   * @param body the message as it arrived, never read and written again
   * @param signature the header X-Razorpay-Signature, as it came
   */
  boolean signedByRazorpay(byte[] body, String signature);

  /**
   * What a message that Razorpay signed is about, in our words. Never fails: what cannot be read is {@code
   * UNREADABLE}.
   *
   * @param eventId the header X-Razorpay-Event-Id, as it came, or null
   */
  ProviderEvent readEvent(byte[] body, @Nullable String eventId);

  /**
   * One of Razorpay's messages, with nothing compared yet.
   *
   * @param eventId Razorpay's id of the message, or null when the header had none of its form
   * @param name Razorpay's name of the event, such as payment.captured, or null when it could not be read
   * @param razorpayPaymentId the payment that it names, when of Razorpay's form
   * @param razorpayOrderId the Razorpay order of that payment, when it has one
   */
  record ProviderEvent(
      @Nullable String eventId,
      @Nullable String name,
      Kind kind,
      @Nullable String razorpayPaymentId,
      @Nullable String razorpayOrderId) {

    /** What the shop does with it. */
    public enum Kind {
      /** Money of a payment is on its way or taken: authorized, captured, or its Razorpay order paid. */
      PAYMENT,
      /** A payment failed. It does not end its attempt: the shopper may try again in the same window. */
      PAYMENT_FAILED,
      /** Kept, and nothing else, such as a refund until #145. */
      OTHER,
      /** Signed, but not what Razorpay documents. */
      UNREADABLE
    }
  }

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
