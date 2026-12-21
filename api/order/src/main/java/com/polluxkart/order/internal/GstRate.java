package com.polluxkart.order.internal;

/**
 * A GST rate in basis points, hundredths of a percent: 1800 is 18%.
 *
 * <p>From 0 to 4000 (40%), the same range as the column {@code gst_rate_bps} of a product and a category,
 * so a rate that the catalog accepts is a rate that the engine accepts.
 */
public record GstRate(int basisPoints) {

  /** The highest rate, 40%, which the catalog allows too. */
  public static final int HIGHEST = 4000;

  public GstRate {
    if (basisPoints < 0 || basisPoints > HIGHEST) {
      throw new IllegalArgumentException(
          "a GST rate is 0 to " + HIGHEST + " basis points, not " + basisPoints);
    }
  }
}
