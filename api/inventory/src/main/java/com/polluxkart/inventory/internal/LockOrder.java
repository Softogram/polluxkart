package com.polluxkart.inventory.internal;

import java.util.Comparator;
import java.util.UUID;

/**
 * The order in which every reservation takes the locks of its stock rows, so that two orders that want the
 * same versions never wait for each other for ever.
 *
 * <p>It is PostgreSQL's order of a {@code uuid}: byte by byte, each byte without a sign. Java's own {@link
 * UUID#compareTo} compares two numbers with a sign, and puts an id whose first bit is set before one whose
 * first bit is not, so it would disagree with {@code ORDER BY sku_id}, which release and consume use.
 */
public final class LockOrder {

  public static final Comparator<UUID> OF_POSTGRESQL = LockOrder::compare;

  private LockOrder() {}

  private static int compare(UUID a, UUID b) {
    int first = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
    return first != 0
        ? first
        : Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
  }
}
