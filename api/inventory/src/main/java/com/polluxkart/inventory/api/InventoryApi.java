package com.polluxkart.inventory.api;

/** What other services may ask inventory. */
public interface InventoryApi {

  /**
   * How long delivery to this pincode takes, and whether cash on delivery is offered there, from the
   * directory and the first delivery area that covers it, with one query. A pincode that the directory does
   * not have, or whose area nobody decided, is an answer too.
   */
  DeliveryEstimate deliveryEstimate(Pincode pincode);
}
