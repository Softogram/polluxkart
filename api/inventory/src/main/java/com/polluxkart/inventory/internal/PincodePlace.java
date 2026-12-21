package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;
import org.jspecify.annotations.Nullable;

/**
 * Where a pincode is: its district, written as people write it, its state, and its point, when the directory
 * gives one.
 */
public record PincodePlace(String district, IndianState state, @Nullable Point point) {

  /** Without a point, the place that the shop has keeps its own: an import only adds what it knows. */
  PincodePlace withPointOf(PincodePlace known) {
    return point != null ? this : new PincodePlace(district, state, known.point());
  }
}
