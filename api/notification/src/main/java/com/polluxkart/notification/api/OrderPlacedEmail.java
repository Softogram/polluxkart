package com.polluxkart.notification.api;

/** Tells a shopper that their order paid in cash is placed, and what it holds. */
public record OrderPlacedEmail(EmailedOrder order) {}
