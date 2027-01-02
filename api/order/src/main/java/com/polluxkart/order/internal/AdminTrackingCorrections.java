package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CorrectTracking;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An admin corrects a mistyped tracking number while its parcel is on its way (#453): the sale's while the order is
 * shipped, the replacement's while that is shipped. The order decides it under its lock, from the number that the
 * admin's page showed, and writes the correction, its audit entry and its event in one transaction. The shipping
 * service is told afterwards, with no transaction open, and shows the parcel with the right number from then on. The
 * design: docs/design/low-level/issue-453-correct-tracking-number.md.
 */
@Service
public class AdminTrackingCorrections {

  private static final Logger LOG = LoggerFactory.getLogger(AdminTrackingCorrections.class);

  private final OrderBook book;
  private final StatusHistory history;
  private final ShipRequests requests;
  private final ReplacementShipRequests replacementRequests;
  private final TrackingCorrections corrections;
  private final ShippingApi shipping;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  AdminTrackingCorrections(
      OrderBook book,
      StatusHistory history,
      ShipRequests requests,
      ReplacementShipRequests replacementRequests,
      TrackingCorrections corrections,
      ShippingApi shipping,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.history = history;
    this.requests = requests;
    this.replacementRequests = replacementRequests;
    this.corrections = corrections;
    this.shipping = shipping;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * A correction as the admin's page is answered.
   *
   * @param number the order's, such as PK2612-00042
   * @param parcel as the shipping service shows it now, with the right number and its link
   */
  public record Corrected(String number, TrackingCorrection correction, Shipment parcel) {}

  /**
   * Corrects the tracking number of the order's parcel that is on its way in the status that the page showed, or
   * answers with the correction that this key made before with the same numbers. A second press that finds the right
   * number there already answers with the correction that put it there, and writes nothing. Call it with no
   * transaction open.
   *
   * @param from the status that the page showed, which names the parcel
   * @param was the number that the page showed
   * @param typed the right number, as the admin typed it
   * @param key the page's own, one for each window
   * @throws ServiceException {@code tracking_not_correctable} for a status in which no parcel is on its way; {@code
   *     tracking_number_invalid} for a number that is not 1 to 40 signs; {@code tracking_number_unchanged} for the
   *     number that the page showed; {@code order_not_found} for a number that no order has; {@code
   *     correction_key_reused} for a key that made another correction; {@code order_status_changed} for an order
   *     that is no longer in that status; {@code tracking_number_changed} when somebody corrected it to another number
   *     since. Nothing changed then
   */
  public Corrected correct(
      UserId admin, String number, OrderStatus from, String was, String typed, UUID key) {
    OrderParcel parcel = OrderParcel.onItsWay(from);
    if (parcel == null) {
      throw new ServiceException(
          OrderErrorCode.TRACKING_NOT_CORRECTABLE, "the page showed the order " + from + ", with no parcel on its way");
    }
    String right = shipping.tidyTrackingNumber(typed);
    if (right.equals(was)) {
      throw new ServiceException(OrderErrorCode.TRACKING_NUMBER_UNCHANGED, "the right number is the number now");
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    Written written =
        Objects.requireNonNull(
            transaction.execute(status -> correctHeld(admin, order, parcel, from, was, right, key)));
    if (written.made()) {
      LOG.atInfo()
          .addKeyValue("event", "order_tracking_corrected")
          .addKeyValue("orderId", order.value())
          .addKeyValue("parcel", parcel.name())
          .log("an admin corrected the tracking number of a parcel on its way");
    }
    return new Corrected(number, written.correction(), bringUpToDate(order, parcel));
  }

  /** The correction that a press found, and whether the press made it. */
  private record Written(TrackingCorrection correction, boolean made) {}

  private Written correctHeld(
      UserId admin, OrderId order, OrderParcel parcel, OrderStatus from, String was, String right, UUID key) {
    // Held until the transaction ends: a move of the order, or another correction, waits here and then reads what this
    // one did. Each statement below comes after the lock, so it reads what was saved while this one waited.
    StatusHistory.Held held =
        history
            .hold(order)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
    Optional<TrackingCorrection> earlier = corrections.withKey(key);
    if (earlier.isPresent()) {
      if (earlier.get().is(order, parcel, was, right)) {
        return new Written(earlier.get(), false);
      }
      throw new ServiceException(
          OrderErrorCode.CORRECTION_KEY_REUSED, "the key made another correction, or this one with other numbers");
    }
    if (held.status() != from) {
      throw new ServiceException(OrderErrorCode.ORDER_STATUS_CHANGED, "the order is " + held.status() + " now");
    }
    List<TrackingCorrection> made = corrections.of(order, parcel);
    @Nullable TrackingCorrection last = made.isEmpty() ? null : made.getLast();
    String now = last == null ? numberLeftWith(order, parcel) : last.to();
    if (!now.equals(was)) {
      if (last != null && now.equals(right)) {
        return new Written(last, false);
      }
      throw new ServiceException(OrderErrorCode.TRACKING_NUMBER_CHANGED, "the number was corrected to another since");
    }
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var correction =
        new TrackingCorrection(UUID.randomUUID(), key, order, parcel, made.size() + 1, was, right, admin, at);
    corrections.write(correction);
    events.publishEvent(
        new AuditEntry(
            UUID.randomUUID(),
            at,
            Mover.admin(admin).actor(),
            AuditedAction.ORDER_TRACKING_CORRECTED,
            held.number(),
            List.of(new AuditEntry.Change(AuditedField.TRACKING_NUMBER, was, right)),
            MDC.get("requestId")));
    events.publishEvent(new TrackingNumberCorrected(order, correction.id()));
    return new Written(correction, true);
  }

  /**
   * Tells the shipping service of every correction of the parcel, in the order that they were made, and answers with
   * the parcel as it shows it now. Those that it heard of before change nothing. Call it with no transaction open.
   *
   * @throws IllegalStateException for a parcel that has no correction
   */
  Shipment bringUpToDate(OrderId order, OrderParcel parcel) {
    UUID shippingKey = shippingKeyOf(order, parcel);
    Shipment shown = null;
    for (TrackingCorrection made : corrections.of(order, parcel)) {
      shown =
          shipping.correctTrackingNumber(
              new CorrectTracking(
                  order, shippingKey, made.key(), made.position(), made.from(), made.to(), made.at()));
    }
    if (shown == null) {
      throw new IllegalStateException("the " + parcel + " parcel of order " + order.value() + " has no correction");
    }
    return shown;
  }

  /** The number that the parcel left with, as its ship request has it. */
  private String numberLeftWith(OrderId order, OrderParcel parcel) {
    return switch (parcel) {
      case SALE -> saleRequestOf(order).trackingNumber();
      case REPLACEMENT -> replacementRequestOf(order).trackingNumber();
    };
  }

  /** The key of the parcel's ship request, which the shipping service recorded the parcel with. */
  private UUID shippingKeyOf(OrderId order, OrderParcel parcel) {
    return switch (parcel) {
      case SALE -> saleRequestOf(order).key();
      case REPLACEMENT -> replacementRequestOf(order).key();
    };
  }

  private ShipRequest saleRequestOf(OrderId order) {
    return requests
        .of(order)
        .orElseThrow(() -> new IllegalStateException("order " + order.value() + " left without its ship request"));
  }

  private ShipRequest replacementRequestOf(OrderId order) {
    return replacementRequests
        .of(order)
        .orElseThrow(
            () ->
                new IllegalStateException("the replacement of order " + order.value() + " left without its request"))
        .request();
  }
}
