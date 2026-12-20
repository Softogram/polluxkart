package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A picture of a product.
 *
 * @param picture its id in the media service
 * @param alt what is to be seen on it, for somebody who cannot see it
 * @param field when it shows only some versions, what they have in common, such as the colour. Otherwise null
 * @param value the choice of those versions, such as "Blue", and null with {@code field}
 */
public record ProductPicture(
    UUID picture, String alt, @Nullable UUID field, @Nullable String value) {}
