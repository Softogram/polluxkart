package com.polluxkart.shipping.api;

import java.util.Objects;
import java.util.UUID;

/** Identifies one courier (#148). It is a type of its own, so that nobody passes an order's id in its place. */
public record CourierId(UUID value) {

  public CourierId {
    Objects.requireNonNull(value, "value");
  }
}
