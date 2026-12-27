package com.polluxkart.order.api;

import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Instant;

/**
 * One line of an order that reached its shopper.
 *
 * @param sku the version, as catalog calls it
 * @param version the name of the version as the order shows it, such as "Black, 8 GB". Empty for a product with only
 *     one
 * @param deliveredAt the first moment the order was marked delivered
 */
public record DeliveredLine(UserId shopper, SkuId sku, String version, Instant deliveredAt) {}
