package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.shared.SkuId;
import java.util.List;
import org.springframework.stereotype.Service;

/** What other services may ask inventory, handed to the part of inventory that knows the answer. */
@Service
class Inventory implements InventoryApi {

  private final DeliveryAreas areas;
  private final Reservations reservations;
  private final Availability availability;

  Inventory(DeliveryAreas areas, Reservations reservations, Availability availability) {
    this.areas = areas;
    this.reservations = reservations;
    this.availability = availability;
  }

  @Override
  public DeliveryEstimate deliveryEstimate(Pincode pincode) {
    return areas.deliveryEstimate(pincode);
  }

  @Override
  public List<Available> available(List<SkuId> skus) {
    if (skus.size() > MOST_VERSIONS) {
      throw new IllegalArgumentException("at most " + MOST_VERSIONS + " versions at once");
    }
    return availability.unitsOf(skus);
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

  @Override
  public ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units) {
    return reservations.sendBack(reservation, units);
  }

  @Override
  public ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units) {
    return reservations.takeBack(reservation, units);
  }
}
