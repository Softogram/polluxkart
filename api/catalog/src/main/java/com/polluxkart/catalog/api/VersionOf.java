package com.polluxkart.catalog.api;

import com.polluxkart.shared.SkuId;

/** Which product a version belongs to. A version never moves to another product. */
public record VersionOf(SkuId sku, ProductId product) {}
