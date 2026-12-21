package com.polluxkart.shipping.internal;

import org.jspecify.annotations.Nullable;

/**
 * What a shopper reads about a parcel.
 *
 * @param courier the courier's name
 * @param link where to follow the parcel, or null when the courier has no tracking page. Then a shopper has
 *     the name and the number
 */
public record Tracking(String courier, String trackingNumber, @Nullable String link) {}
