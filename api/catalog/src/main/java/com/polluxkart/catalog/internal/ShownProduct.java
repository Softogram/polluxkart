package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One product as a shopper sees it now, as a card does, also one that is not sold any more.
 *
 * @param onSale published, with at least one version switched on
 * @param pricePaise the lowest of its versions that are switched on, or null when none is
 * @param mrpPaise of that version
 * @param onlyVersion when exactly one version is switched on
 * @param picture its id in the media service, of the first picture. Null only for a product without pictures
 */
public record ShownProduct(
    UUID id,
    boolean onSale,
    String slug,
    String name,
    String brand,
    @Nullable Long pricePaise,
    @Nullable Long mrpPaise,
    boolean severalPrices,
    @Nullable UUID onlyVersion,
    @Nullable UUID picture,
    @Nullable String alt) {}
