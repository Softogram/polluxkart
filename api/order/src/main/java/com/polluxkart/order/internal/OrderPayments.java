package com.polluxkart.order.internal;

import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * A shopper's payments of their own orders (#138, #139). Order checks whose order it is and whether it waits for its
 * payment, then asks payment with the order's stored total: payment never asks order, and never takes an amount from
 * a browser.
 *
 * <p>Opens no transaction: payment opens its own, and asks Razorpay with none open.
 */
@Service
public class OrderPayments {

  /**
   * How long after it was placed an order may be paid: Razorpay's window closes itself then, a few minutes before the
   * stock that the order holds is given back.
   */
  static final Duration TIME_TO_PAY = Duration.ofMinutes(Placements.HOLD_MINUTES - 5);

  /** No payment starts with less time than this left to pay. */
  static final Duration LEAST_TIME_LEFT = Duration.ofMinutes(2);

  /**
   * A payment that Razorpay's window can take.
   *
   * @param attempt counts the order's attempts from 1
   * @param keyId the shop's public key at Razorpay, never the secret
   * @param amount the order's total, which Razorpay's order holds
   * @param payBefore when Razorpay's window closes itself
   * @param secondsLeft from now until then
   */
  public record Started(
      int attempt,
      String keyId,
      String razorpayOrderId,
      Money amount,
      String currency,
      Instant payBefore,
      long secondsLeft) {}

  /**
   * Whether "Pay now" would start a payment of the order (#141).
   *
   * @param payBefore when the time to pay ends, while the order waits for an online payment. Null otherwise
   */
  public record CanPay(PayNow payNow, @Nullable Instant payBefore) {

    public CanPay {
      Objects.requireNonNull(payNow, "payNow");
      if ((payNow == PayNow.NOT_WAITING) != (payBefore == null)) {
        throw new IllegalArgumentException("an order has a time to pay exactly while it waits for its payment");
      }
    }
  }

  /** What a shopper is told of a payment that is genuine and right so far. */
  public enum Checked {
    /** The money is taken, and the order is confirmed. */
    PAID,
    /** Razorpay has not taken the money yet. The same question a moment later may get another answer. */
    WAITING
  }

  private final ShopperOrders orders;
  private final PaymentApi payments;
  private final PaidOrders paid;
  private final Clock clock;

  OrderPayments(ShopperOrders orders, PaymentApi payments, PaidOrders paid, Clock clock) {
    this.orders = orders;
    this.payments = payments;
    this.paid = paid;
    this.clock = clock;
  }

  /**
   * Starts a payment of the shopper's own order, or answers with the one that this key started.
   *
   * @throws ServiceException {@code order_not_found} for another shopper's order, as for one that does not exist;
   *     {@code order_not_awaiting_payment}, {@code payment_too_late}, {@code payment_attempts_used_up}, {@code
   *     payment_being_created}; {@code payment_being_checked} while a payment of the order is with Razorpay already;
   *     and {@code payment_unavailable} when Razorpay did not create its order
   */
  public Started start(UserId shopper, String number, UUID idempotencyKey) {
    ShownOrder order = orders.one(shopper, number);
    if (!waits(order)) {
      throw new ServiceException(
          OrderErrorCode.ORDER_NOT_AWAITING_PAYMENT, "the order is " + order.status() + ", " + order.paymentStatus());
    }
    Instant payBefore = payBeforeOf(order);
    if (tooLate(payBefore)) {
      throw new ServiceException(OrderErrorCode.PAYMENT_TOO_LATE, "the time to pay the order is nearly over");
    }

    StartedPayment started =
        payments.start(new StartPayment(order.id(), order.number(), order.total(), idempotencyKey));

    return switch (started.outcome()) {
      case CREATED -> {
        if (!started.amount().equals(order.total()) || !"INR".equals(started.currency())) {
          throw new IllegalStateException("payment started another amount than the order's total");
        }
        yield new Started(
            started.attempt(),
            Objects.requireNonNull(started.keyId()),
            Objects.requireNonNull(started.razorpayOrderId()),
            started.amount(),
            started.currency(),
            payBefore,
            Math.max(0, Duration.between(clock.instant(), payBefore).toSeconds()));
      }
      case BEING_CREATED ->
          throw new ServiceException(OrderErrorCode.PAYMENT_BEING_CREATED, "the same key is still at work");
      case NOT_CREATED ->
          throw new ServiceException(
              OrderErrorCode.PAYMENT_UNAVAILABLE, "Razorpay did not create attempt " + started.attempt());
      case ATTEMPTS_USED_UP ->
          throw new ServiceException(OrderErrorCode.PAYMENT_ATTEMPTS_USED_UP, "the order has every attempt");
      case BEING_CHECKED ->
          throw new ServiceException(
              OrderErrorCode.PAYMENT_BEING_CHECKED, "an attempt of the order has a payment already");
    };
  }

  /**
   * Whether "Pay now" would start a payment of this order now, by the same rules as {@link #start}, and until when it
   * may be paid. Starts nothing and asks Razorpay nothing; payment is asked only about an order that waits for an
   * online payment. A payment being checked comes before the time, so that a shopper who paid in the last minutes is
   * not told that the time is over.
   */
  public CanPay canPay(ShownOrder order) {
    if (!waits(order)) {
      return new CanPay(PayNow.NOT_WAITING, null);
    }
    Instant payBefore = payBeforeOf(order);
    NextAttempt next = payments.nextAttempt(order.id());
    if (next == NextAttempt.BEING_CHECKED) {
      return new CanPay(PayNow.BEING_CHECKED, payBefore);
    }
    if (tooLate(payBefore)) {
      return new CanPay(PayNow.TOO_LATE, payBefore);
    }
    if (next == NextAttempt.ATTEMPTS_USED_UP) {
      return new CanPay(PayNow.ATTEMPTS_USED_UP, payBefore);
    }
    return new CanPay(PayNow.YES, payBefore);
  }

  /**
   * The order waits for an online payment. An order paid in cash never does: orders_status_fits_payment allows
   * AWAITING to online orders alone.
   */
  private static boolean waits(ShownOrder order) {
    return order.status() == OrderStatus.PENDING_PAYMENT && order.paymentStatus() == PaymentStatus.AWAITING;
  }

  /** When Razorpay's window closes itself: counted from placing, so trying again never makes it later. */
  private static Instant payBeforeOf(ShownOrder order) {
    return order.placedAt().plus(TIME_TO_PAY);
  }

  /** Too little of the time to pay is left to start a payment. */
  private boolean tooLate(Instant payBefore) {
    return Duration.between(clock.instant(), payBefore).compareTo(LEAST_TIME_LEFT) < 0;
  }

  /**
   * Checks what Razorpay's window reported about a payment of the shopper's own order, and confirms the order once the
   * money is taken. Sent again, it answers with where the payment stands then, and changes nothing twice.
   *
   * @throws ServiceException {@code order_not_found} for another shopper's order, as for one that does not exist;
   *     {@code payment_not_verified} when Razorpay did not sign the report for this order; {@code
   *     payment_being_checked} when the payment is not what was asked, or its order cannot be confirmed; and {@code
   *     payment_check_unavailable} when Razorpay did not say
   */
  public Checked verify(UserId shopper, String number, String razorpayPaymentId, String razorpaySignature) {
    ShownOrder order = orders.one(shopper, number);

    VerifiedPayment said = payments.verify(new VerifyPayment(order.id(), razorpayPaymentId, razorpaySignature));

    return switch (said.outcome()) {
      case CAPTURED -> {
        if (!paid.confirm(Objects.requireNonNull(said.captured()))) {
          throw new ServiceException(
              OrderErrorCode.PAYMENT_BEING_CHECKED, "the money is taken, and the order cannot be confirmed");
        }
        yield Checked.PAID;
      }
      case NOT_CAPTURED_YET -> Checked.WAITING;
      case NOT_GENUINE ->
          throw new ServiceException(OrderErrorCode.PAYMENT_NOT_VERIFIED, "the report is not signed for this order");
      case MISMATCHED ->
          throw new ServiceException(OrderErrorCode.PAYMENT_BEING_CHECKED, "the payment is not what was asked");
      case UNAVAILABLE ->
          throw new ServiceException(OrderErrorCode.PAYMENT_CHECK_UNAVAILABLE, "Razorpay did not say");
    };
  }
}
