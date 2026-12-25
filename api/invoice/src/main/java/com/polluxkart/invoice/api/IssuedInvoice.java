package com.polluxkart.invoice.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * An invoice that was issued. Nothing changes it any more.
 *
 * @param number such as PK/26-27/000123, at most 16 signs
 * @param issuedAt its date is the day of this moment in India
 * @param buyer as the invoice names them, whatever happened to their address since
 * @param total what the buyer pays, GST included
 */
public record IssuedInvoice(
    OrderId order, String number, Instant issuedAt, IssueInvoice.Buyer buyer, Money total) {

  public IssuedInvoice {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
    Objects.requireNonNull(buyer, "buyer");
    Objects.requireNonNull(total, "total");
  }
}
