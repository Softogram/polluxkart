package com.polluxkart.invoice.api;

/** What other services may ask about the shop as a seller, whose details every GST invoice prints. */
public interface InvoiceApi {

  /**
   * The shop's tax details as they are now. Read them anew each time, because an admin may change them at any moment.
   * Whoever needs them later too keeps a copy, as an order keeps the state that its GST was worked out from.
   */
  StoreTaxDetails taxDetails();
}
