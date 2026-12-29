package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * Tells a shopper that the shop paid back the cash of their returned order (#402). It names the amount, the way and
 * the bank's reference, which are the shop's, and never the UPI ID or bank account that the money went to, which are
 * the shopper's.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 * @param amount what was paid back: the whole cash that the shopper paid on delivery
 * @param reference the number that the shop's bank gave the payment, which the shopper's statement shows too
 */
public record CashPaidBackEmail(String number, String page, Money amount, Way way, String reference) {

  /** How the money went. */
  public enum Way {
    UPI,
    BANK_TRANSFER
  }

  public CashPaidBackEmail {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(page, "page");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(way, "way");
    Objects.requireNonNull(reference, "reference");
    if (amount.paise() <= 0) {
      throw new IllegalArgumentException("a payback gives back something, not " + amount.paise() + " paise");
    }
  }
}
