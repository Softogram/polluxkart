package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.TrackingNumberCorrectedEmail;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.Shipment;
import java.util.List;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows a correction of a tracking number (#453), after it is saved: the shipping service hears of it, also
 * when the admin's press lost its connection before it told it, and the shopper gets one email with the right link.
 * Neither has a transaction, because they call shipping, identity and notification.
 */
@Component
class CorrectedTrackingNumbers {

  private final OrderBook book;
  private final TrackingCorrections corrections;
  private final AdminTrackingCorrections correcting;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  CorrectedTrackingNumbers(
      OrderBook book,
      TrackingCorrections corrections,
      AdminTrackingCorrections correcting,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.corrections = corrections;
    this.correcting = correcting;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** Every correction of the parcel, in order: those that shipping heard of before change nothing. */
  @ApplicationModuleListener(id = "order.tracking_number_to_shipping", propagation = Propagation.NOT_SUPPORTED)
  void tellShipping(TrackingNumberCorrected corrected) {
    TrackingCorrection made = correctionOf(corrected);
    correcting.bringUpToDate(made.order(), made.parcel());
  }

  /**
   * One email for each correction, with the courier, the right number and its link, never the wrong number, which may
   * be another shopper's parcel. The key names the correction, so a repeat of the event writes no second email. A
   * correction that a newer one followed sends nothing: the newer one's email carries the newest number. A shopper who
   * deleted the account since is told nothing (#167).
   */
  @ApplicationModuleListener(id = "order.tracking_corrected_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(TrackingNumberCorrected corrected) {
    OrderId id = corrected.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    TrackingCorrection made = correctionOf(corrected);
    List<TrackingCorrection> ofTheParcel = corrections.of(id, made.parcel());
    if (ofTheParcel.getLast().position() > made.position()) {
      return;
    }
    // Shipping first, so that the email shows the parcel with the right number and its link.
    Shipment parcel = correcting.bringUpToDate(id, made.parcel());
    notification.send(
        "order.tracking_corrected/" + made.id(),
        shopper.email(),
        new TrackingNumberCorrectedEmail(
            OrderEmails.emailed(order),
            parcel.courier(),
            parcel.trackingNumber(),
            parcel.trackingLink(),
            made.parcel() == OrderParcel.REPLACEMENT));
  }

  private TrackingCorrection correctionOf(TrackingNumberCorrected corrected) {
    return corrections
        .withId(corrected.correction())
        .filter(made -> made.order().equals(corrected.order()))
        .orElseThrow(
            () -> new IllegalStateException("no correction " + corrected.correction() + " for its event"));
  }
}
