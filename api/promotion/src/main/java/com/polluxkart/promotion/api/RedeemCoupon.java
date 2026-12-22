package com.polluxkart.promotion.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.util.Objects;

/**
 * A use of a coupon for one order that is being placed.
 *
 * @param order the order that the use belongs to, and its idempotency key: an order takes one use at most
 * @param code as the shopper typed it, or as {@link CouponCheck#code()} gave it back
 * @param goods the order's goods, GST included, before the discount
 * @param discount what the quote took off, which must still be what the coupon takes off these goods
 */
public record RedeemCoupon(OrderId order, UserId shopper, String code, Money goods, Money discount) {

  public RedeemCoupon {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(goods, "goods");
    Objects.requireNonNull(discount, "discount");
  }
}
