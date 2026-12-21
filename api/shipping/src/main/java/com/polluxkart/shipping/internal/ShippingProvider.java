package com.polluxkart.shipping.internal;

/**
 * Whoever books the parcels and knows where a shopper can follow one. All shipping work goes through it, so
 * that a Shiprocket adapter can take the place of the manual one later (E20-02) and no caller changes.
 */
public interface ShippingProvider {

  /** What a shopper reads about a parcel: who carries it, its number, and where to follow it. */
  Tracking tracking(Courier courier, TrackingNumber number);
}
