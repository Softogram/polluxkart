package com.polluxkart.catalog.api;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies one product, such as the Galaxy A56, with all its versions. It lives here and not in the shared kernel,
 * because only services that may ask catalog need it, such as the wishlist of the cart.
 */
public record ProductId(UUID value) {

  public ProductId {
    Objects.requireNonNull(value, "value");
  }
}
