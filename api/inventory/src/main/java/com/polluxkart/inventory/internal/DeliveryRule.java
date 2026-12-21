package com.polluxkart.inventory.internal;

/** What an admin said about a delivery area. */
public enum DeliveryRule {
  /** Nothing yet. Shoppers there read that the shop cannot say how long delivery takes. */
  NOT_DECIDED,
  /** The shop delivers there in a number of days. */
  IN_DAYS,
  /** The shop does not deliver there. */
  NOT_DELIVERED
}
