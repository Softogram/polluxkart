package com.polluxkart.catalog.internal;

import com.polluxkart.shared.Money;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One version of a product, with its own price and stock, such as the black one with 128 GB. */
public record Sku(UUID id, Content content) {

  /**
   * @param code the number of the article on our own lists and labels
   * @param mrp the highest price that the law allows
   * @param weightGrams with the packaging
   * @param active false when this version is not sold any more
   * @param options the choice for each specification that makes versions, by the id of the field
   */
  public record Content(
      String code,
      Money mrp,
      Money price,
      @Nullable Integer weightGrams,
      boolean active,
      Map<UUID, String> options) {}
}
