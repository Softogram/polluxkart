package com.polluxkart.inventory.internal;

/**
 * What "low" means: a version runs low when what shoppers can still buy is this many or fewer. One number
 * for the whole shop.
 *
 * @param units 0 to 1000. With 0, only a version with nothing left to sell runs low
 * @param version counts the changes, so that two admins cannot overwrite each other without noticing
 */
public record LowStockLimit(int units, long version) {

  public static final int MOST = 1000;

  /** Also when the number is exactly the limit. */
  public boolean isLow(int available) {
    return available <= units;
  }
}
