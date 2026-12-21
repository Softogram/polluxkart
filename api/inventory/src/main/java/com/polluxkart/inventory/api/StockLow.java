package com.polluxkart.inventory.api;

import com.polluxkart.shared.SkuId;
import java.time.Instant;
import java.util.UUID;

/**
 * A version of a product ran low: a movement took what shoppers can still buy from above the limit to the
 * limit or below. It comes once each time that happens, and again only after the number rose above the
 * limit. A change of the limit itself publishes nothing.
 *
 * @param sku the version, as catalog knows it
 * @param available what shoppers can still buy right after the movement, on hand minus held
 * @param onHand units in the shop right after it
 * @param reserved units of those that are held for orders
 * @param limit what "low" meant at that moment
 * @param movement the id of the movement that did it, in the history of the version
 * @param at when the movement happened
 */
public record StockLow(
    SkuId sku, int available, int onHand, int reserved, int limit, UUID movement, Instant at) {}
