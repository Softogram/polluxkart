package com.polluxkart.cart.api;

import com.polluxkart.shared.SkuId;

/**
 * One line of a cart: a version and how many of it, and never a price.
 *
 * @param quantity 1 to 10
 */
public record CartLine(SkuId sku, int quantity) {}
