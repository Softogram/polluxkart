package com.polluxkart.catalog.internal;

import java.util.UUID;

/**
 * A product as it stands in a list.
 *
 * @param slug the last part of its web address
 * @param category the one that it stands in, and not the one around that
 * @param country where it was made, as two letters
 * @param price the lowest of the versions that fit the filters
 * @param severalPrices whether another of those costs more, so that the price needs a "from"
 * @param picture its id in the media service
 * @param alt what is to be seen on the picture
 */
public record ProductCard(
    String slug,
    String name,
    String brand,
    Category category,
    String country,
    Price price,
    boolean severalPrices,
    UUID picture,
    String alt) {

  /** @param slug the last part of its web address */
  public record Category(String slug, String name) {}
}
