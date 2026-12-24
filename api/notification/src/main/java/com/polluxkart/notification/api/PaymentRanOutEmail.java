package com.polluxkart.notification.api;

/**
 * Tells a shopper who started paying an order that its time to pay ran out, so it is cancelled (#142). It names no
 * amount, no product and no address: the order's page has them.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 */
public record PaymentRanOutEmail(String number, String page) {}
