package com.polluxkart.inventory.internal;

import java.util.List;

/**
 * The first of some pincodes, and how many there are in all.
 *
 * @param first in the order of their digits
 */
public record SomePincodes(List<PincodeAt> first, int count) {

  public SomePincodes {
    first = List.copyOf(first);
  }

  public static SomePincodes none() {
    return new SomePincodes(List.of(), 0);
  }
}
