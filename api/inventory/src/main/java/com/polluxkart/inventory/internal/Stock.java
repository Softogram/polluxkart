package com.polluxkart.inventory.internal;

import java.util.UUID;

/**
 * How many units of one version of a product the shop has.
 *
 * @param skuId the id of the version in catalog
 * @param onHand units in the shop
 * @param reserved units of those that are held for orders that have not left yet
 */
public record Stock(UUID skuId, int onHand, int reserved) {

  /** What a version has before its first movement. */
  public static Stock none(UUID skuId) {
    return new Stock(skuId, 0, 0);
  }

  /** What shoppers can still buy. */
  public int available() {
    return onHand - reserved;
  }
}
