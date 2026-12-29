package com.polluxkart.order.internal;

/** How the shop sent the cash of a returned order back to its shopper, from the shop's bank (#402). */
public enum PaybackWay {
  /** To a UPI ID, such as name@bank. */
  UPI,
  /** To a bank account, by NEFT, RTGS or IMPS: its account number and the IFSC of its branch. */
  BANK_TRANSFER
}
