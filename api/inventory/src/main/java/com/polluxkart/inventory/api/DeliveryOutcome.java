package com.polluxkart.inventory.api;

/** What the shop can say about delivery to a pincode. Each is an answer, and none is an error. */
public enum DeliveryOutcome {
  /** The area of the pincode has a number of days. */
  IN_DAYS,
  /** Admins said that the shop does not deliver to the area of the pincode. */
  NOT_DELIVERED,
  /** Nobody has decided anything about the area of the pincode yet, so the shop promises nothing there. */
  NOT_DECIDED,
  /** The pincode is not in the directory that was imported. */
  UNKNOWN_PINCODE
}
