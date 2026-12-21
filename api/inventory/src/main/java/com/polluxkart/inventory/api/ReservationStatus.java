package com.polluxkart.inventory.api;

/**
 * Where a reservation stands. It moves one way only: from active to committed or released, and from
 * committed to released or consumed. Released and consumed are the end.
 */
public enum ReservationStatus {
  /** The units are held for an order that is not confirmed yet, until its hold time ends. */
  ACTIVE,
  /** The units are held for a confirmed order, with no end. */
  COMMITTED,
  /** The units were given back. */
  RELEASED,
  /** The units left the shop with their order. */
  CONSUMED
}
