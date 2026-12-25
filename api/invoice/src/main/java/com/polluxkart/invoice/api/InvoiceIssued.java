package com.polluxkart.invoice.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * An order got its invoice. It is published in the transaction that saves the invoice, so it exists exactly when the
 * invoice does, and once for each.
 *
 * @param number such as PK/26-27/000123
 */
public record InvoiceIssued(OrderId order, String number, Instant issuedAt) {

  public InvoiceIssued {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
  }
}
