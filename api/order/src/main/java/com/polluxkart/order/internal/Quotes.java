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
import com.polluxkart.order.internal.persistence.CashRules;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The checkout quote: what a shopper's cart costs, delivered to one of their own addresses, from today's prices,
 * stock and delivery areas. It writes nothing and holds nothing.
 *
 * <p>It asks five questions of other services, however many lines the cart has, and two of its own tables: the rule
 * of the delivery fee, and the rule of cash on delivery with the shopper's open cash orders. It opens no transaction of its own, because no service may be called inside one
 * ({@code ServiceCallGuard}).
 */
@Service
public class Quotes {

  /**
   * The shop is registered in Uttar Pradesh (owner decision, 2026-09-17). It becomes a setting with the tax settings
   * of #154, and stays one constant until then (delegated choice, 2026-12-22).
   */
  static final IndianState SHOP = IndianState.UTTAR_PRADESH;

  private final ShoppersApi shoppers;
  private final CartApi cart;
  private final CatalogApi catalog;
  private final InventoryApi inventory;
  private final DeliveryFees deliveryFees;
  private final CashRules cashRules;

  Quotes(
      ShoppersApi shoppers,
      CartApi cart,
      CatalogApi catalog,
      InventoryApi inventory,
      DeliveryFees deliveryFees,
      CashRules cashRules) {
    this.shoppers = shoppers;
    this.cart = cart;
    this.catalog = catalog;
    this.inventory = inventory;
    this.deliveryFees = deliveryFees;
    this.cashRules = cashRules;
  }

  /**
   * @param address one of the shopper's own saved addresses
   * @throws ServiceException {@code delivery_address_not_found} when it is not in their book, also when it is
   *     somebody else's
   */
  public Quote quote(UserId shopper, UUID address, PaymentMethod paymentMethod) {
    DeliveryAddress to = shoppers.addressOf(shopper, address);
    if (to == null) {
      throw new ServiceException(
          OrderErrorCode.DELIVERY_ADDRESS_NOT_FOUND, "no address " + address + " in the shopper's book");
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
    return Pricing.quote(
        to, lines, versions, available, delivery, paymentMethod, fee, cash.rule(), cash.openOrders(), SHOP);
  }
}
