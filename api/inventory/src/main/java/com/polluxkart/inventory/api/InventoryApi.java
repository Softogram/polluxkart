package com.polluxkart.inventory.api;

/** What other services may ask inventory. */
public interface InventoryApi {

  /**
   * How long delivery to this pincode takes, from the directory and the rule of its zone, with one query. A
   * pincode that the directory does not have, or whose zone nobody decided, is an answer too.
   */
  DeliveryEstimate deliveryEstimate(Pincode pincode);
}
