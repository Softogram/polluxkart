package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.internal.persistence.StoreSettings;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** What every page for shoppers says about who sells (#171), read for everybody. */
@Service
public class SellerDetails {

  private final StoreSettings store;

  SellerDetails(StoreSettings store) {
    this.store = store;
  }

  /** In one query. Null while the details or the contact are missing, so that no page shows half a seller. */
  public @Nullable ShownSeller shown() {
    return store.read().shown();
  }
}
