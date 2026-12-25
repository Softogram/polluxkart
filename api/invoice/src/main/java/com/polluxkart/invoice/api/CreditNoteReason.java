package com.polluxkart.invoice.api;

/** Why an invoice is taken back (#157). The caller that asks for the credit note names it. */
public enum CreditNoteReason {
  /** The courier brought the parcel back to the shop. */
  SENT_BACK,
  /** The shopper returned the order, and the shop accepted it. */
  RETURNED
}
