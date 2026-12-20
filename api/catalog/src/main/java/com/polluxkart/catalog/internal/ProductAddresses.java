package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.persistence.Products;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Where every product on sale stands, in parts, because there can be many. */
@Service
public class ProductAddresses {

  private final Products products;

  ProductAddresses(Products products) {
    this.products = products;
  }

  /** @param slugs the last part of the web address of each, from A to Z */
  public record Part(List<String> slugs, boolean isLast) {}

  /**
   * It goes on behind an address, and not behind a number of products. So nothing is left out and nothing
   * comes twice, also when somebody changes the shop between two parts.
   */
  public Part after(@Nullable String slug, int size) {
    // One more than asked for says whether there is another part.
    List<String> found = products.slugsShownAfter(slug == null ? "" : slug, size + 1);
    return found.size() > size ? new Part(found.subList(0, size), false) : new Part(found, true);
  }
}
