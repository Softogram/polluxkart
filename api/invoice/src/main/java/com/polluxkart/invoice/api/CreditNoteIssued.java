package com.polluxkart.invoice.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * The invoice of an order was taken back. It is published in the transaction that saves the credit note, so it exists
 * exactly when the credit note does, and once for each.
 *
 * @param number such as CN/26-27/000012
 */
public record CreditNoteIssued(OrderId order, String number, Instant issuedAt) {

  public CreditNoteIssued {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
  }
}
