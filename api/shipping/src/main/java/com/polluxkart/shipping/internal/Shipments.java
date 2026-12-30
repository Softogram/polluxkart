package com.polluxkart.shipping.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import com.polluxkart.shipping.internal.persistence.Couriers;
import com.polluxkart.shipping.internal.persistence.ShipmentBook;
import com.polluxkart.shipping.internal.persistence.ShipmentBook.Saved;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The parcels that leave the shop (#149). Each is recorded once for its key, and its link is made from its courier's
 * tracking page whenever it is read, so a corrected page mends the links of old parcels too (#148). The design:
 * docs/design/low-level/issue-149-pack-and-ship.md.
 */
@Service
class Shipments implements ShippingApi {

  private final Couriers couriers;
  private final ShipmentBook book;
  private final ShippingProvider provider;
  private final Clock clock;

  Shipments(Couriers couriers, ShipmentBook book, ShippingProvider provider, Clock clock) {
    this.couriers = couriers;
    this.book = book;
    this.provider = provider;
    this.clock = clock;
  }

  @Override
  public Parcel checkParcel(CourierId courier, String trackingNumber) {
    Courier found =
        couriers
            .find(courier.value())
            .orElseThrow(
                () ->
                    new ServiceException(
                        ShippingErrorCode.COURIER_NOT_FOUND, "there is no courier " + courier.value()));
    if (found.status() != CourierStatus.OFFERED) {
      throw new ServiceException(ShippingErrorCode.COURIER_HIDDEN, "the courier " + found.id() + " is hidden");
    }
    return new Parcel(courier, TrackingNumber.of(trackingNumber).value());
  }

  @Override
  public Shipment record(RecordShipment asked) {
    var parcel = asked.parcel();
    // Checked again: what the database keeps must be a tracking number as a form tidies it.
    String number = new TrackingNumber(parcel.trackingNumber()).value();
    book.add(
        asked.order().value(),
        asked.key(),
        parcel.courier().value(),
        number,
        clock.instant().truncatedTo(ChronoUnit.MICROS));
    Saved saved =
        book.withKey(asked.key())
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "order " + asked.order().value() + " has another parcel on its way, with another key"));
    boolean same =
        saved.orderId().equals(asked.order().value())
            && saved.courier().id().equals(parcel.courier().value())
            && saved.trackingNumber().equals(number);
    if (!same) {
      throw new IllegalStateException("the key " + asked.key() + " recorded another parcel");
    }
    return shown(saved);
  }

  @Override
  public Shipment markDelivered(OrderId order, UUID key, Instant at) {
    book.markDelivered(order.value(), key, at.truncatedTo(ChronoUnit.MICROS));
    Saved parcel =
        book.withKey(key)
            .filter(saved -> saved.orderId().equals(order.value()))
            .orElseThrow(
                () -> new IllegalStateException("order " + order.value() + " has no parcel of the key " + key));
    if (parcel.sentBackAt() != null) {
      throw new IllegalStateException("the parcel of order " + order.value() + " came back, and was never delivered");
    }
    return shown(parcel);
  }

  @Override
  public Shipment markSentBack(OrderId order, Instant at) {
    book.markSentBack(order.value(), at.truncatedTo(ChronoUnit.MICROS));
    List<Saved> parcels = book.of(List.of(order));
    if (parcels.isEmpty()) {
      throw new IllegalStateException("order " + order.value() + " came back without a parcel");
    }
    Saved parcel = parcels.getLast();
    if (parcel.deliveredAt() != null) {
      throw new IllegalStateException("the parcel of order " + order.value() + " was delivered, and never came back");
    }
    return shown(parcel);
  }

  @Override
  public List<Shipment> shipmentsOf(List<OrderId> orders) {
    return book.of(orders).stream().map(this::shown).toList();
  }

  private Shipment shown(Saved saved) {
    Tracking tracking = provider.tracking(saved.courier(), new TrackingNumber(saved.trackingNumber()));
    return new Shipment(
        saved.id(),
        new OrderId(saved.orderId()),
        new CourierId(saved.courier().id()),
        tracking.courier(),
        tracking.trackingNumber(),
        tracking.link(),
        saved.recordedAt(),
        saved.deliveredAt(),
        saved.sentBackAt());
  }
}
