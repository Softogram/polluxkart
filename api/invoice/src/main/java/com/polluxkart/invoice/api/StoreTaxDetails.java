package com.polluxkart.invoice.api;

import com.polluxkart.shared.IndianState;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The shop as the tax office knows it.
 *
 * @param state where the shop is registered. It decides which GST a sale carries, so it is always there, also in a new
 *     shop
 * @param seller null until an admin has typed the details in
 * @param complete everything that a GST invoice prints about the seller is there, the signature included
 */
public record StoreTaxDetails(IndianState state, @Nullable Seller seller, boolean complete) {

  public StoreTaxDetails {
    Objects.requireNonNull(state, "state");
  }

  /**
   * @param legalName as on the GST certificate, which may differ from the name of the shop
   * @param gstin the shop's GST registration number, 15 letters and digits
   * @param addressLine1 the first line of the registered address, whose state is that of the shop
   */
  public record Seller(
      String legalName,
      String gstin,
      String addressLine1,
      @Nullable String addressLine2,
      String city,
      String pincode) {}
}
