package com.polluxkart.inventory.api;

import com.polluxkart.shared.SkuId;

/**
 * How many units of one version can be bought now.
 *
 * @param units in the shop and not held for an order. 0 for a version that was never received. For other services
 *     only: a shopper is told at most whether there is one
 */
public record Available(SkuId sku, int units) {}
