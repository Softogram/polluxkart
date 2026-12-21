package com.polluxkart.inventory.internal;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * How many units of one version of a product the shop has.
 *
 * @param skuId the id of the version in catalog
 * @param onHand units in the shop
 * @param reserved units of those that are held for orders that have not left yet
 */
public record Stock(UUID skuId, int onHand, int reserved) {

  /** What a version has before its first movement. */
  public static Stock none(UUID skuId) {
    return new Stock(skuId, 0, 0);
  }

  /** What shoppers can still buy. */
  public int available() {
    return onHand - reserved;
  }

  /**
   * One for each version that was asked for, once and in the order asked. A version without a row has never
   * had a movement, so it has nothing: a list of the rows alone would leave it out.
   *
   * @param found the rows of the database for those versions
   */
  static List<Stock> ofEach(List<UUID> asked, Collection<Stock> found) {
    Map<UUID, Stock> rows =
        found.stream().collect(Collectors.toMap(Stock::skuId, Function.identity()));
    return new LinkedHashSet<>(asked)
        .stream().map(sku -> rows.getOrDefault(sku, none(sku))).toList();
  }
}
