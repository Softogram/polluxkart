package com.polluxkart.catalog.internal;

import org.jspecify.annotations.Nullable;

/**
 * @param products how many fit all filters
 * @param lowest the lowest price in paise of what fits the other filters, so a shopper sees how far the
 *     filter by price can go. Null when nothing is left, as {@code highest}
 */
public record ListSummary(long products, @Nullable Long lowest, @Nullable Long highest) {}
