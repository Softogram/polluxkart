package com.polluxkart.order.internal;

import com.polluxkart.shipping.api.Shipment;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The parcels of one order, oldest first as shipping gives them: the sale's, and once its replacement left, the
 * replacement's (#435). The replacement ships only after the sale was delivered, so its parcel is always the second, and
 * an order has no third: a replacement of a replacement is cut.
 */
final class Parcels {

  private Parcels() {}

  /** The parcel of the sale (#149), once the order left. */
  static @Nullable Shipment saleOf(List<Shipment> parcels) {
    return parcels.isEmpty() ? null : parcels.getFirst();
  }

  /** The parcel of the replacement, once it left. */
  static @Nullable Shipment replacementOf(List<Shipment> parcels) {
    return parcels.size() < 2 ? null : parcels.get(1);
  }
}
