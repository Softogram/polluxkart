package com.polluxkart.inventory.api;

/** What the shop can say about delivery to a pincode. Each is an answer, and none is an error. */
public enum DeliveryOutcome {
  /** An admin gave its zone a number of days. */
  IN_DAYS,
  /** An admin said that the shop does not deliver to its zone. */
  NOT_DELIVERED,
  /** Nobody has said anything about its zone yet, so the shop promises nothing there. */
  NOT_DECIDED,
  /** The pincode is not in the directory that was imported. */
  UNKNOWN_PINCODE
}
