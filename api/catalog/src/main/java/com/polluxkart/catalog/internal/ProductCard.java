package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A product as it stands in a list.
 *
 * @param id what a wishlist knows it by
 * @param slug the last part of its web address
 * @param category the one that it stands in, and not the one around that
 * @param country where it was made, as two letters
 * @param price the lowest of the versions that fit the filters
 * @param severalPrices whether another of those costs more, so that the price needs a "from"
 * @param onlyVersion the version when exactly one of the product fits, which a card can then add to a cart.
 *     Null when several do, because a card cannot know which of them the shopper wants
 * @param picture its id in the media service
 * @param alt what is to be seen on the picture
 */
public record ProductCard(
    UUID id,
    String slug,
    String name,
    String brand,
    Category category,
    String country,
    Price price,
    boolean severalPrices,
    @Nullable UUID onlyVersion,
    UUID picture,
    String alt) {

  /** @param slug the last part of its web address */
  public record Category(String slug, String name) {}
}
