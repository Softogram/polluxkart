package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What an admin looks for. Null means all.
 *
 * @param text a part of the name or of the model number, or the whole code of a version
 */
public record ProductSearch(
    @Nullable String text,
    Product.@Nullable Status status,
    @Nullable UUID category,
    @Nullable UUID brand) {}
