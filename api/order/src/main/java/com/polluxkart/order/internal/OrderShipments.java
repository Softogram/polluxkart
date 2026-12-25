package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.util.List;
import java.util.Optional;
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

  /** The order's parcel on its way, the newest if it had several. Nothing before it left. Call it with no transaction. */
  public Optional<Shipment> of(OrderId order) {
    List<Shipment> parcels = shipping.shipmentsOf(List.of(order));
    return parcels.isEmpty() ? Optional.empty() : Optional.of(parcels.getLast());
  }
}
