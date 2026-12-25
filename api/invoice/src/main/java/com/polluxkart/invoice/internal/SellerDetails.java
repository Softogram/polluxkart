package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.StoreTaxDetails;
import com.polluxkart.invoice.internal.persistence.StoreSettings;
import org.springframework.stereotype.Service;

/** Tells other services who the seller is. It never gives out the signature. */
@Service
class SellerDetails implements InvoiceApi {

  private final StoreSettings store;

  SellerDetails(StoreSettings store) {
    this.store = store;
  }

  @Override
  public StoreTaxDetails taxDetails() {
    SavedSettings now = store.read();
    TaxSettings settings = now.typed().settings();
    TaxSettings.Details details = settings.details();
    return new StoreTaxDetails(
        settings.state(),
        details == null
            ? null
            : new StoreTaxDetails.Seller(
                details.legalName(),
                details.gstin(),
                details.addressLine1(),
                details.addressLine2(),
                details.city(),
                details.pincode()),
        now.complete());
  }
}
