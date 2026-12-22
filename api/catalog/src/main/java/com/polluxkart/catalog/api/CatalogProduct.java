package com.polluxkart.catalog.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import org.jspecify.annotations.Nullable;

/**
 * One product as a shopper sees it now, as a card in a list shows it, also one that is not sold any more.
 *
 * @param onSale whether a shopper may buy it now: it is published, and at least one of its versions is switched on
 * @param slug the last part of the address of its page
 * @param name such as "Galaxy A56"
 * @param price the lowest price of its versions on sale, with all taxes. Null when it is not on sale
 * @param mrp of that version, the highest price that the law allows. Null when it is not on sale
 * @param discountPercent how much less than the MRP the price is, rounded down. 0 when it is not on sale
 * @param severalPrices whether another of its versions on sale costs more, so that the price needs a "from"
 * @param onlyVersion its version when exactly one is on sale, which can go into a cart without a choice
 * @param picture its first picture. Null only for a product without pictures, which was never on sale
 */
public record CatalogProduct(
    ProductId id,
    boolean onSale,
    String slug,
    String name,
    String brand,
    @Nullable Money price,
    @Nullable Money mrp,
    int discountPercent,
    boolean severalPrices,
    @Nullable SkuId onlyVersion,
    @Nullable CatalogPicture picture) {}
