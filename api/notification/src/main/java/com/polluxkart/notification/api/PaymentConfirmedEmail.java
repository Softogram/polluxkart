package com.polluxkart.notification.api;

/** Tells a shopper that the shop has the payment of their order, and what the order holds. */
public record PaymentConfirmedEmail(EmailedOrder order) {}
