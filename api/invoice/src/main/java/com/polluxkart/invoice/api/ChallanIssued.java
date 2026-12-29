package com.polluxkart.invoice.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * The goods of an order's invoice leave again, with a delivery challan (#434). It is published in the transaction that
 * saves the challan, so it exists exactly when the challan does, and once for each.
 *
 * @param number such as DC/26-27/000001
 */
public record ChallanIssued(OrderId order, String number, Instant issuedAt) {

  public ChallanIssued {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(issuedAt, "issuedAt");
  }
}
