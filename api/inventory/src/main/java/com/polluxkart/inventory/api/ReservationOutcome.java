package com.polluxkart.inventory.api;

/** What became of a request to hold stock. Each is an answer, and none is an error. */
public enum ReservationOutcome {
  /** The units of every line are held, now or by the first request with the same key. */
  RESERVED,
  /** Nothing is held, because at least one version has too few units that are free. */
  OUT_OF_STOCK,
  /**
   * The first request with this key held the units, and they have been given back since. Nothing is held
   * now, and another try needs a new key.
   */
  RELEASED
}
