package com.polluxkart.cart.api;

import java.time.Instant;
import java.util.UUID;

/**
 * One product in an account's wishlist, for its owner's copy of their data.
 *
 * @param product the id of the product in catalog
 * @param name of the product, such as "Galaxy A56"
 */
public record SavedWish(UUID product, String name, String brand, Instant addedAt) {}
