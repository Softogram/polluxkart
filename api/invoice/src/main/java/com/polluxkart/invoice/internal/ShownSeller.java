package com.polluxkart.invoice.internal;

import com.polluxkart.shared.IndianState;
import java.util.Objects;

/**
 * Who sells in the shop, as every page for shoppers shows it (#171). The details hold the invoice prefix too, which no
 * page shows: whoever writes this out names each field that it shows.
 *
 * @param state where the shop is registered, the state of its address
 */
public record ShownSeller(IndianState state, TaxSettings.Details details, Contact contact) {

  public ShownSeller {
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(details, "details");
    Objects.requireNonNull(contact, "contact");
  }
}
