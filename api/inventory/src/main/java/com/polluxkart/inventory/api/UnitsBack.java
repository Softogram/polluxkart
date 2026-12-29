package com.polluxkart.inventory.api;

import com.polluxkart.shared.SkuId;
import java.util.Objects;

/**
 * How many units of one version of a reservation go back on sale after its parcel came back (#152), or after the shop
 * accepted the return of its order (#401): those that passed the shop's check. The others were written off, and never
 * go back.
 *
 * @param units from 0 to the units that the reservation held of the version
 */
public record UnitsBack(SkuId sku, int units) {

  public UnitsBack {
    Objects.requireNonNull(sku, "sku");
    if (units < 0) {
      throw new IllegalArgumentException("units back cannot be below 0, got " + units);
    }
  }
}
