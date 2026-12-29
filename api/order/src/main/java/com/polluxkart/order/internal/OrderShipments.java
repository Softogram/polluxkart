package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The parcel of an order, once it left (#149), as shipping keeps it, with its link made from its courier's tracking
 * page as it is now. The caller has checked who asks: shipping knows no shopper.
 */
@Service
public class OrderShipments {

  private final ShippingApi shipping;

  OrderShipments(ShippingApi shipping) {
    this.shipping = shipping;
  }

  /**
   * The parcels of an order: the sale's once it left, and its replacement's once that left (#435).
   *
   * @param sale null before the order left
   * @param replacement null for an order with no replacement on its way or delivered
   */
  public record OfTheOrder(@Nullable Shipment sale, @Nullable Shipment replacement) {}

  /** The order's parcels, with one call. Call it with no transaction. */
  public OfTheOrder of(OrderId order) {
    List<Shipment> parcels = shipping.shipmentsOf(List.of(order));
    return new OfTheOrder(Parcels.saleOf(parcels), Parcels.replacementOf(parcels));
  }
}
