package com.polluxkart.inventory.internal;

/** Why a stock number changed. As the rules of the table stock_movements say. */
public enum Reason {
  /** New units arrived. Only admins write it. */
  RECEIPT,
  /** An admin corrected the number, with a {@link Cause}. */
  ADJUSTMENT,
  /** Units were held for an order. */
  RESERVE,
  /** Held units became free again. */
  RELEASE,
  /** Held units left the shop with their order. */
  SALE,
  /** Units came back from a shopper. */
  RETURN,
  /** Units came back because the courier could not deliver them. */
  RTO
}
