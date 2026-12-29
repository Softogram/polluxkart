package com.polluxkart.invoice.internal.gstr1;

/** A paper as table 13 of GSTR-1 counts it: its kind, its number and its place in the numbers of its year. */
public sealed interface Numbered permits Document, Challan {

  /** The rows of table 13 that the shop fills, in their order there. */
  enum Nature {
    INVOICES,
    CREDIT_NOTES,
    /** Row 12, for goods that move without a sale, such as a replacement (#434). */
    DELIVERY_CHALLANS
  }

  Nature nature();

  /** Such as PK/26-27/000123. */
  String number();

  /** Its place in the numbers of its financial year. */
  long running();
}
