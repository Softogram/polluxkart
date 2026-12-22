package com.polluxkart.cart.api;

import com.polluxkart.shared.SkuId;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * An account's cart, for its owner's copy of their data.
 *
 * @param lines the newest first
 */
public record SavedCart(Instant createdAt, Instant changedAt, List<Line> lines) {

  public SavedCart {
    lines = List.copyOf(lines);
  }

  /**
   * @param product the name of its product, or null when catalog no longer knows the version
   * @param choices what makes the version different from the others, such as "Black, 128 GB"
   */
  public record Line(
      SkuId sku,
      @Nullable String product,
      @Nullable String brand,
      @Nullable String choices,
      int quantity,
      Instant addedAt) {}
}
