package com.polluxkart.inventory.api;

/**
 * Where a reservation stands. It moves one way only: from active to committed or released, from committed to
 * released or consumed, and from consumed to sent back. Released and sent back are the end.
 */
public enum ReservationStatus {
  /** The units are held for an order that is not confirmed yet, until its hold time ends. */
  ACTIVE,
  /** The units are held for a confirmed order, with no end. */
  COMMITTED,
  /** The units were given back. */
  RELEASED,
  /** The units left the shop with their order. */
  CONSUMED,
  /**
   * The courier brought the order's parcel back undelivered (#152), and the units that passed the shop's check went
   * back on sale.
   */
  SENT_BACK
}
