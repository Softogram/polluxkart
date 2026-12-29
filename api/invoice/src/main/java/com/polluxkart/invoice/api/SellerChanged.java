package com.polluxkart.invoice.api;

import java.time.Instant;
import java.util.Objects;

/**
 * Every page for shoppers shows something else about the seller now (#171): the legal name, the GSTIN, the registered
 * address, the state, customer care or the grievance officer. It is published in the transaction of the change, and
 * the website hears it so that no shopper reads the old details. A new invoice prefix or signature changes no page, and
 * publishes nothing.
 *
 * @param changedAt when the admin saved
 */
public record SellerChanged(Instant changedAt) {

  public SellerChanged {
    Objects.requireNonNull(changedAt, "changedAt");
  }
}
