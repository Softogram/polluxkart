package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.ReservationId;
import java.util.Objects;

/**
 * An admin began shipping the replacement of an order at REPLACEMENT_DUE with this parcel (#435). It is written before
 * the challan is asked for, and from then on the order moves only to REPLACEMENT_SHIPPED, by the steps of {@link
 * AdminReplacementShipping}, with the request's key and admin. Nothing changes or deletes it.
 *
 * @param request the parcel, the key of the press that wrote it, and the admin, as for a sale (#149)
 * @param reservation the reservation whose units leave with the parcel: the replacement's own, or the one that held
 *     them again after the sweeper gave the first back
 */
public record ReplacementShipRequest(ShipRequest request, ReservationId reservation) {

  public ReplacementShipRequest {
    Objects.requireNonNull(request, "request");
    Objects.requireNonNull(reservation, "reservation");
  }
}
