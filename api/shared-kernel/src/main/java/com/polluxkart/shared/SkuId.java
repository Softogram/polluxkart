package com.polluxkart.shared;

import java.util.Objects;
import java.util.UUID;

/** Identifies one buyable variant, such as "128 GB, black". It is shared because inventory counts SKUs, without depending on catalog. */
public record SkuId(UUID value) {

  public SkuId {
    Objects.requireNonNull(value, "value");
  }
}
