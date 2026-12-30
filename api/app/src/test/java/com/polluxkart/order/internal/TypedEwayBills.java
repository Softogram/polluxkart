package com.polluxkart.order.internal;

import java.util.concurrent.atomic.AtomicLong;

/**
 * E-way bill numbers for tests (#431): twelve digits, a new one each time in a run of the tests, which share one
 * database, so that no two parcels name one by chance. The portal gives the real ones.
 */
public final class TypedEwayBills {

  private static final AtomicLong LAST = new AtomicLong(431_000_000_000L);

  private TypedEwayBills() {}

  /** A number that no parcel of this run named before. */
  public static String next() {
    return String.valueOf(LAST.incrementAndGet());
  }
}
