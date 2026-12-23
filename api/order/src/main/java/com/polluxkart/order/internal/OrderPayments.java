package com.polluxkart.order.internal;

import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * A shopper's payments of their own orders (#138). Order checks whose order it is and whether it waits for its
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

  private final ShopperOrders orders;
  private final PaymentApi payments;
  private final Clock clock;

  OrderPayments(ShopperOrders orders, PaymentApi payments, Clock clock) {
    this.orders = orders;
    this.payments = payments;
    this.clock = clock;
  }

  /**
   * Starts a payment of the shopper's own order, or answers with the one that this key started.
   *
   * @throws ServiceException {@code order_not_found} for another shopper's order, as for one that does not exist;
   *     {@code order_not_awaiting_payment}, {@code payment_too_late}, {@code payment_attempts_used_up}, {@code
   *     payment_being_created}; and {@code payment_unavailable} when Razorpay did not create its order
   */
  public Started start(UserId shopper, String number, UUID idempotencyKey) {
    ShownOrder order = orders.one(shopper, number);
    // An order paid in cash never awaits a payment: orders_status_fits_payment allows AWAITING to online orders alone.
    if (order.status() != OrderStatus.PENDING_PAYMENT || order.paymentStatus() != PaymentStatus.AWAITING) {
      throw new ServiceException(
          OrderErrorCode.ORDER_NOT_AWAITING_PAYMENT, "the order is " + order.status() + ", " + order.paymentStatus());
    }
    Instant payBefore = order.placedAt().plus(TIME_TO_PAY);
    if (Duration.between(clock.instant(), payBefore).compareTo(LEAST_TIME_LEFT) < 0) {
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
    };
  }
}
