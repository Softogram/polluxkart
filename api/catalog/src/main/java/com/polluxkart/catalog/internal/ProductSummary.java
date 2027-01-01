package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One line in an admin's list of products.
 *
 * @param category the name of its category, as {@code brand} for the brand
 * @param versions how many of its versions are sold
 * @param lowestPricePaise of those, or null when there is none
 * @param picture the id of the first of its pictures, which stands in lists, or null when it has none
 */
public record ProductSummary(
    UUID id,
    String name,
    Product.Status status,
    String category,
    String brand,
    int versions,
    @Nullable Long lowestPricePaise,
    @Nullable UUID picture) {}
