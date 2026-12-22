package com.polluxkart.order.internal;

/** How a shopper means to pay for an order. */
public enum PaymentMethod {
  /** With Razorpay, before the order is packed: UPI, a card or net banking. */
  ONLINE,
  /** In cash to the courier, where admins offer it (#327), within the rule of cash on delivery (#134). */
  CASH_ON_DELIVERY
}
