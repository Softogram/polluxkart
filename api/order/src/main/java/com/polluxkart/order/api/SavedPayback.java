package com.polluxkart.order.api;

import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The cash of a returned order paid in cash, which the shop paid back to its shopper (#402), for the shopper's copy of
 * their data. Where the money went is the shopper's own: they gave it by phone or email.
 *
 * @param number the number of the order, such as PK2612-00042
 * @param way UPI or BANK_TRANSFER
 * @param upiId where a payback by UPI went. Null for a bank transfer
 * @param accountNumber where a bank transfer went. Null for UPI
 * @param ifsc the branch of that account. Null for UPI
 * @param reference the number that the shop's bank gave the payment
 */
public record SavedPayback(
    String number,
    Money amount,
    String way,
    @Nullable String upiId,
    @Nullable String accountNumber,
    @Nullable String ifsc,
    String reference,
    Instant paidBackAt) {

  public SavedPayback {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(way, "way");
    Objects.requireNonNull(reference, "reference");
    Objects.requireNonNull(paidBackAt, "paidBackAt");
  }
}
