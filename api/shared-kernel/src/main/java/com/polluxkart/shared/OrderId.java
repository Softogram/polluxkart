package com.polluxkart.shared;

import java.util.Objects;
import java.util.UUID;

/** Identifies an order. It is shared because payment and invoice refer to orders, without depending on order. */
public record OrderId(UUID value) {

  public OrderId {
    Objects.requireNonNull(value, "value");
  }
}
