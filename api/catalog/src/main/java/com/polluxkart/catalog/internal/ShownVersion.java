package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One version as a shopper sees it now, also one that is not sold any more.
 *
 * @param onSale switched on, and its product is on sale
 * @param slug the last part of the address of its product
 * @param name of its product
 * @param picture its id in the media service: the first picture that shows one of the version's choices, or
 *     else the first one of the product. Null only for a product without pictures
 * @param hsnCode of its product, as {@code gstRateBps}. A product on sale always has both
 */
public record ShownVersion(
    UUID id,
    boolean onSale,
    String slug,
    String name,
    String brand,
    long pricePaise,
    long mrpPaise,
    @Nullable UUID picture,
    @Nullable String alt,
    @Nullable String hsnCode,
    @Nullable Integer gstRateBps) {

  /** One choice that makes a version, such as "colour" and "Black". */
  public record Choice(UUID sku, String key, String value) {}
}
