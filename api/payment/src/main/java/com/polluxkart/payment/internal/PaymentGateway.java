package com.polluxkart.payment.internal;

import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.List;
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
   * @param razorpayRefundId the refund that a message of a refund names, of Razorpay's form (#145)
   */
  record ProviderEvent(
      @Nullable String eventId,
      @Nullable String name,
      Kind kind,
      @Nullable String razorpayPaymentId,
      @Nullable String razorpayOrderId,
      @Nullable String razorpayRefundId) {

    /** What the shop does with it. */
    public enum Kind {
      /** Money of a payment is on its way or taken: authorized, captured, or its Razorpay order paid. */
      PAYMENT,
      /** A payment failed. It does not end its attempt: the shopper may try again in the same window. */
      PAYMENT_FAILED,
      /** A refund was processed, or failed (#145). */
      REFUND,
      /** Kept, and nothing else, such as a refund that was only created. */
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
   * Every payment of one of Razorpay's orders, in Razorpay's order, each checked to pay that order (#142). It also
   * names payments that the shop never heard of, such as one made in the last seconds whose report never came. It
   * only reads, so it is asked again, at most twice more, when the connection failed or Razorpay was busy.
   *
   * @param razorpayOrderId such as order_Qs9vE2kXb1T0aZ
   * @throws GatewayFailure when Razorpay did not say, or said something that this shop does not understand
   */
  List<ProviderPayment> paymentsOf(String razorpayOrderId);

  /**
   * A payment, as Razorpay said it, with nothing compared yet.
   *
   * @param razorpayOrderId which of Razorpay's orders it pays
   * @param paise in the smallest unit of the currency
   * @param currency such as INR
   * @param createdAt when Razorpay created it, to the second. Razorpay counts the time in which it may still capture
   *     it from here (#143)
   */
  record ProviderPayment(
      String id, String razorpayOrderId, long paise, String currency, State state, Instant createdAt) {

    /** Where the money is. */
    public enum State {
      /** At work, such as a UPI request that waits in the shopper's app. It may still be paid. */
      PENDING,
      /** The bank set the money aside for the shop, and it is not taken yet. */
      AUTHORIZED,
      /** It did not go through. Razorpay may still authorize it late. */
      FAILED,
      CAPTURED,
      /** It was taken, and all of it went back. */
      REFUNDED;

      /** Whether the money is the shop's, or was. */
      public boolean taken() {
        return this == CAPTURED || this == REFUNDED;
      }
    }
  }

  /**
   * Asks Razorpay to give back this much of a captured payment, as a normal refund (#145). The refund's id is both
   * Razorpay's idempotency key and its receipt, and the body is made of these alone, so asking again for the same
   * refund never makes a second one. Asked again, at most twice more, when the connection failed or Razorpay was busy,
   * which includes a {@code 409} while another request with the key is at work.
   *
   * @param refund the shop's id of the refund
   * @throws GatewayFailure when Razorpay did not say that it made it: {@code REFUSED} when it refused, and any other
   *     kind when it may have made it after all
   */
  ProviderRefund refund(String razorpayPaymentId, Money amount, UUID refund);

  /**
   * The refunds of a payment, at most 100, the newest first as Razorpay lists them: where a refund whose answer never
   * came is found by its receipt. It only reads, so it is asked again, at most twice more, when the connection failed
   * or Razorpay was busy.
   *
   * @throws GatewayFailure when Razorpay did not say, or said something that this shop does not understand
   */
  List<ProviderRefund> refundsOf(String razorpayPaymentId);

  /**
   * One refund. It only reads, so it is asked again, at most twice more, when the connection failed or Razorpay was
   * busy.
   *
   * @param razorpayRefundId such as rfnd_ and 14 letters or digits
   * @throws GatewayFailure when Razorpay did not say, or said something that this shop does not understand
   */
  ProviderRefund fetchRefund(String razorpayRefundId);

  /**
   * A refund, as Razorpay said it, with nothing compared yet.
   *
   * @param paise in the smallest unit of the currency
   * @param receipt what the shop sent as its receipt, or null when it has none, such as an auto-refund of Razorpay's
   */
  record ProviderRefund(
      String id, String razorpayPaymentId, long paise, String currency, State state, @Nullable String receipt) {

    /** Where the money of a refund is. */
    public enum State {
      /** Razorpay made it, and is sending it. */
      PENDING,
      /** Razorpay sent it: its last word. */
      PROCESSED,
      /** It did not go through. */
      FAILED
    }
  }
}
