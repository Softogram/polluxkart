package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReserveStock;
import org.springframework.stereotype.Service;

/** What other services may ask inventory, handed to the part of inventory that knows the answer. */
@Service
class Inventory implements InventoryApi {

  private final DeliveryAreas areas;
  private final Reservations reservations;

  Inventory(DeliveryAreas areas, Reservations reservations) {
    this.areas = areas;
    this.reservations = reservations;
  }

  @Override
  public DeliveryEstimate deliveryEstimate(Pincode pincode) {
    return areas.deliveryEstimate(pincode);
  }

  @Override
  public Reservation reserve(ReserveStock command) {
    return reservations.reserve(command);
  }

  @Override
  public ReservationMove commit(ReservationId reservation) {
    return reservations.commit(reservation);
  }

  @Override
  public ReservationMove release(ReservationId reservation) {
    return reservations.release(reservation);
  }

  @Override
  public ReservationMove consume(ReservationId reservation) {
    return reservations.consume(reservation);
  }
}
