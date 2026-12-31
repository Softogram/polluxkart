package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A version that shoppers can buy: it is switched on, and its product is on sale.
 *
 * @param code the number of the article on our own lists and labels
 * @param productName such as "Galaxy A56"
 * @param choices what makes it different from the other versions, such as "Black, 128 GB", in the order of
 *     the fields of the category. Empty for a product with one version
 * @param picture the id of the first picture of its product that shows it, else of the first one, as the shop
 *     shows it, or null when the product has none
 */
public record SkuOnSale(
    UUID id, String code, UUID product, String productName, String choices, @Nullable UUID picture) {}
