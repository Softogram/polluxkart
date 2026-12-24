package com.polluxkart.order.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.cart.api.CartLine;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.order.internal.persistence.CashRules;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The checkout quote: what a shopper's cart costs, delivered to one of their own addresses, from today's prices,
 * stock and delivery areas. It writes nothing and holds nothing.
 *
 * <p>It asks six questions of other services, however many lines the cart has, a seventh of promotion when the
 * shopper typed a coupon code, and two of its own tables: the rule of the delivery fee, and the rule of cash on
 * delivery with the shopper's open cash orders. It opens no transaction of its own, because no service may be called
 * inside one ({@code ServiceCallGuard}).
 */
@Service
public class Quotes {

  /**
   * Quotes with a coupon code, of one shopper. A page asks again after each choice, which a person never does 60 times
   * in 15 minutes; somebody who guesses codes does (delegated choice, 2026-12-22).
   */
  static final Limit COUPON_CHECKS = new Limit("coupon_checks_per_account", 60, Duration.ofMinutes(15));

  private final ShoppersApi shoppers;
  private final CartApi cart;
  private final CatalogApi catalog;
  private final InventoryApi inventory;
  private final DeliveryFees deliveryFees;
  private final CashRules cashRules;
  private final PromotionApi promotion;
  private final InvoiceApi invoice;
  private final RateLimiter limiter;

  Quotes(
      ShoppersApi shoppers,
      CartApi cart,
      CatalogApi catalog,
      InventoryApi inventory,
      DeliveryFees deliveryFees,
      CashRules cashRules,
      PromotionApi promotion,
      InvoiceApi invoice,
      RateLimiter limiter) {
    this.shoppers = shoppers;
    this.cart = cart;
    this.catalog = catalog;
    this.inventory = inventory;
    this.deliveryFees = deliveryFees;
    this.cashRules = cashRules;
    this.promotion = promotion;
    this.invoice = invoice;
    this.limiter = limiter;
  }

  /**
   * @param address one of the shopper's own saved addresses
   * @param coupon the code that the shopper typed. Null or blank for none
   * @param placing the order that this quote is for, while it is being placed; null for the page's quote
   * @throws ServiceException {@code delivery_address_not_found} when it is not in their book, also when it is
   *     somebody else's, and {@code rate_limited} for too many quotes with a code
   */
  public Quote quote(
      UserId shopper,
      UUID address,
      PaymentMethod paymentMethod,
      @Nullable String coupon,
      @Nullable OrderId placing) {
    DeliveryAddress to = shoppers.addressOf(shopper, address);
    if (to == null) {
      throw new ServiceException(
          OrderErrorCode.DELIVERY_ADDRESS_NOT_FOUND, "no address " + address + " in the shopper's book");
    }
    CouponCheck check = null;
    if (coupon != null && !coupon.isBlank()) {
      limiter.count(COUPON_CHECKS, shopper.value().toString());
      check = promotion.check(shopper, coupon, placing);
    }
    List<CartLine> lines = cart.linesOf(shopper);
    // A cart holds at most 50 lines, and catalog and inventory answer for 100 at once.
    List<CatalogVersion> versions =
        lines.isEmpty() ? List.of() : catalog.versions(lines.stream().map(CartLine::sku).toList());
    List<SkuId> onSale = versions.stream().filter(CatalogVersion::onSale).map(CatalogVersion::sku).toList();
    List<Available> available = onSale.isEmpty() ? List.of() : inventory.available(onSale);
    DeliveryEstimate delivery = inventory.deliveryEstimate(new Pincode(to.pincode()));
    // Read anew for every quote, so that a change of the rule counts from the next one on.
    DeliveryFeeRule fee = deliveryFees.rule().rule();
    // Also when online payment was chosen, so that the page can say before the choice whether cash is possible.
    CashRules.ForShopper cash = cashRules.forShopper(shopper.value());
    // The state where the shop is registered now. The quote keeps it, and an order takes it from there, so that no
    // change of the settings in between can part an order's state from its taxes.
    IndianState shop = invoice.taxDetails().state();
    return Pricing.quote(
        to, lines, versions, available, delivery, paymentMethod, fee, cash.rule(), cash.openOrders(), shop, check);
  }
}
