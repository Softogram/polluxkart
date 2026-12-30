package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.order.internal.persistence.Consignments;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.Replacements;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.nio.charset.StandardCharsets;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An admin ships the replacement of an order at REPLACEMENT_DUE with a courier and a tracking number (#435), as {@link
 * AdminShipping} ships a sale. The order service first makes sure of the replacement's units and writes its request
 * under the order's lock, so that from then on the order moves only to REPLACEMENT_SHIPPED; then, with no transaction
 * open, the challan is issued, the sale's parcel marked delivered if its listener has not done it yet, the
 * replacement's parcel recorded, its units sold and the order moved, each safe to repeat. A failure after the request
 * leaves an order that the same parcel finishes. Nothing charges, refunds or issues an invoice. A replacement worth the
 * limit of e-way bills or more leaves only with the number of its e-way bill, as a sale does (#431). The designs:
 * docs/design/low-level/issue-435-ship-replacement.md and docs/design/low-level/issue-431-e-way-bills.md.
 */
@Service
public class AdminReplacementShipping {

  private static final Logger LOG = LoggerFactory.getLogger(AdminReplacementShipping.class);

  /**
   * How many times the units are held again after a reservation was given back. Each new one is committed at once, so
   * a second time comes only after a press that stopped between holding and committing, more than 45 minutes ago.
   */
  static final int MOST_HOLDS_AGAIN = 3;

  private final OrderBook book;
  private final Replacements replacements;
  private final ReplacementShipRequests requests;
  private final ShipRequests saleRequests;
  private final Consignments consignments;
  private final StatusHistory history;
  private final OrderStates states;
  private final InvoiceApi invoices;
  private final ShippingApi shipping;
  private final InventoryApi inventory;
  private final Clock clock;
  private final TransactionTemplate transaction;

  AdminReplacementShipping(
      OrderBook book,
      Replacements replacements,
      ReplacementShipRequests requests,
      ShipRequests saleRequests,
      Consignments consignments,
      StatusHistory history,
      OrderStates states,
      InvoiceApi invoices,
      ShippingApi shipping,
      InventoryApi inventory,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.replacements = replacements;
    this.requests = requests;
    this.saleRequests = saleRequests;
    this.consignments = consignments;
    this.history = history;
    this.states = states;
    this.invoices = invoices;
    this.shipping = shipping;
    this.inventory = inventory;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * What a shipping of a replacement gives: the move, the challan and the parcel.
   *
   * @param challanNumber such as DC/26-27/000001
   */
  public record Shipped(String number, Instant shippedAt, String challanNumber, Shipment shipment) {}

  /**
   * Ships the replacement, or finishes a shipping of the same parcel that began before, also with another key, or
   * answers with what this key did before. Call it with no transaction open.
   *
   * @param from the status that the admin's page showed. Shipping begins only while the order is still there
   * @param typedNumber the tracking number as the admin typed it
   * @param typedEwayBill the e-way bill number as the admin typed it, or none
   * @param key the page's own, one for each dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not REPLACEMENT_DUE, before anything is
   *     read; {@code order_not_found}; {@code courier_not_found}, {@code courier_hidden} or {@code
   *     tracking_number_invalid} for a parcel that cannot leave; {@code order_status_changed} when the order is not at
   *     REPLACEMENT_DUE any more, or was never; {@code eway_bill_number_invalid}, {@code eway_bill_needed} or {@code
   *     eway_bill_number_used} for its e-way bill; {@code invoice_not_found}, {@code invoice_taken_back}, {@code
   *     invoice_settings_incomplete} or {@code invoice_numbers_used_up} while no challan could be issued; {@code
   *     replacement_out_of_stock} when the replacement's units were given back and too few are free now; {@code
   *     order_being_shipped} when shipping began with another parcel; {@code move_key_reused} for this key with another
   *     parcel. Nothing changed then, but for the challan's four: when they come after the request, the request
   *     stays, and the same parcel finishes once they are mended
   */
  public Shipped ship(
      UserId admin,
      String number,
      OrderStatus from,
      CourierId courier,
      String typedNumber,
      @Nullable String typedEwayBill,
      UUID key) {
    if (Transitions.allowed(from, OrderStatus.REPLACEMENT_SHIPPED, Mover.Kind.ADMIN).isEmpty()) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin ships a replacement that is due only");
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    ReplacementShipRequest request = requests.of(order).orElse(null);
    if (request == null) {
      request = begin(order, admin, from, courier, typedNumber, typedEwayBill, key);
    }
    requireSameParcel(
        request.request(), order, courier, Tidy.text(typedNumber), EwayBillNumber.tidy(typedEwayBill), key);
    return finish(request, number);
  }

  /**
   * Checks what can be checked before the request, so that a refusal leaves an order whose replacement still waits,
   * holds the units again if they were given back, and writes the request. Answers with the request that another press
   * wrote first, if one did.
   */
  private ReplacementShipRequest begin(
      OrderId order,
      UserId admin,
      OrderStatus from,
      CourierId courier,
      String typedNumber,
      @Nullable String typedEwayBill,
      UUID key) {
    Parcel parcel = shipping.checkParcel(courier, typedNumber);
    String ewayBill = EwayBillNumber.checked(typedEwayBill);
    Replacements.Replacement replacement =
        replacements
            .of(order)
            .orElseThrow(
                () ->
                    new ServiceException(
                        OrderErrorCode.ORDER_STATUS_CHANGED, "the order has no replacement that is due"));
    consignments.ofReplacement(order).requireEwayBill(ewayBill);
    invoices.requireChallanIssuable(order);
    ReservationId stock = held(order, replacement.reservation());
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var asked =
        new ReplacementShipRequest(
            new ShipRequest(order, key, parcel.courier(), parcel.trackingNumber(), ewayBill, admin, at), stock);
    return Objects.requireNonNull(transaction.execute(status -> written(asked, from)));
  }

  /**
   * The reservation that holds the replacement's units now. Its listener commits it (#403), and so does this, which
   * changes nothing once it is committed. One that the sweeper gave back is answered here: every unit of every line is
   * held again, with a key made from the one given back, so that two presses at once share the new one, and it is
   * committed at once.
   *
   * @throws ServiceException {@code replacement_out_of_stock} when too few units are free to hold them again
   */
  private ReservationId held(OrderId order, ReservationId first) {
    ReservationId held = first;
    for (int again = 0; again <= MOST_HOLDS_AGAIN; again++) {
      ReservationMove committed = inventory.commit(held);
      if (committed.outcome() == MoveOutcome.DONE) {
        return held;
      }
      LOG.atWarn()
          .addKeyValue("event", "replacement_stock_held_again")
          .addKeyValue("orderId", order.value())
          .addKeyValue("reservationId", held.value())
          .addKeyValue("status", committed.status())
          .log("the replacement of an order lost its stock, and holds it again before it ships");
      List<ReserveStock.Line> lines =
          book.unitsOf(order).stream().map(units -> new ReserveStock.Line(units.sku(), units.quantity())).toList();
      Reservation reserved =
          inventory.reserve(new ReserveStock(againKeyOf(order, held), order, lines, AdminReplacements.HOLD_MINUTES));
      if (reserved.outcome() == ReservationOutcome.OUT_OF_STOCK) {
        throw new ServiceException(
            OrderErrorCode.REPLACEMENT_OUT_OF_STOCK, "too few units are free to hold the replacement of this order again");
      }
      // Held now, or by an earlier press with this key and given back since: the next turn commits it, or holds again.
      held = Objects.requireNonNull(reserved.id(), "a reservation that was made has an id");
    }
    throw new IllegalStateException(
        "the replacement of order " + order.value() + " lost its stock " + (MOST_HOLDS_AGAIN + 1) + " times");
  }

  /** The key that holds the units again after this reservation was given back, the same for every press. */
  static UUID againKeyOf(OrderId order, ReservationId givenBack) {
    return UUID.nameUUIDFromBytes(
        ("order.replacement_stock_again/" + order.value() + "/" + givenBack.value())
            .getBytes(StandardCharsets.UTF_8));
  }

  /** Under the order's lock: the request of another press, or this one, written while the order is as the page saw. */
  private ReplacementShipRequest written(ReplacementShipRequest asked, OrderStatus from) {
    OrderId order = asked.request().order();
    var held =
        history
            .hold(order)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
    // A statement of its own, after the lock, so that it reads a request that was saved while this one waited.
    Optional<ReplacementShipRequest> first = requests.of(order);
    if (first.isPresent()) {
      return first.get();
    }
    if (held.status() != from) {
      throw new ServiceException(
          OrderErrorCode.ORDER_STATUS_CHANGED, "the order is " + held.status() + ", not " + from + " as the page saw");
    }
    requests.write(asked);
    LOG.atInfo()
        .addKeyValue("event", "replacement_shipping_began")
        .addKeyValue("orderId", order.value())
        .addKeyValue("courierId", asked.request().courier().value())
        .log("an admin began shipping the replacement of an order");
    return asked;
  }

  /** A press continues the request when it asks for the same parcel, its e-way bill included, whatever its key. */
  private void requireSameParcel(
      ShipRequest request,
      OrderId order,
      CourierId courier,
      @Nullable String tidyNumber,
      @Nullable String tidyEwayBill,
      UUID key) {
    if (tidyNumber != null && request.sameParcel(new Parcel(courier, tidyNumber), tidyEwayBill)) {
      return;
    }
    if (request.key().equals(key)) {
      throw new ServiceException(OrderErrorCode.MOVE_KEY_REUSED, "the key began shipping another parcel");
    }
    OrderStatus now = book.payable(order).map(PayableOrder::status).orElse(OrderStatus.REPLACEMENT_DUE);
    if (now == OrderStatus.REPLACEMENT_DUE) {
      throw new ServiceException(OrderErrorCode.ORDER_BEING_SHIPPED, "shipping of the replacement began with another parcel");
    }
    throw new ServiceException(OrderErrorCode.ORDER_STATUS_CHANGED, "the order is " + now + " already");
  }

  /** The steps after the request, with no transaction open, each a repeat when it was done before. */
  private Shipped finish(ReplacementShipRequest written, String number) {
    ShipRequest request = written.request();
    OrderId order = request.order();
    IssuedChallan challan = invoices.issueChallan(order);
    saleParcelDelivered(order);
    Shipment shipment = shipping.record(new RecordShipment(order, request.parcel(), request.key()));
    ReservationMove consumed = inventory.consume(written.reservation());
    if (consumed.outcome() != MoveOutcome.DONE && consumed.status() != ReservationStatus.CONSUMED) {
      LOG.atError()
          .addKeyValue("event", "replacement_stock_not_consumed")
          .addKeyValue("orderId", order.value())
          .addKeyValue("reservationStatus", consumed.status().name())
          .log("the stock of a replacement that is being shipped is not held for it");
      throw new IllegalStateException(
          "the reservation of the replacement of order " + number + " is " + consumed.status());
    }
    Moved moved =
        states.move(
            new Move(
                order,
                OrderStatus.REPLACEMENT_DUE,
                OrderStatus.REPLACEMENT_SHIPPED,
                Mover.admin(request.askedBy()),
                null,
                request.key()));
    LOG.atInfo()
        .addKeyValue("event", "replacement_shipped")
        .addKeyValue("orderId", order.value())
        .addKeyValue("challanNumber", challan.number())
        .log("the replacement of an order was shipped");
    return new Shipped(number, moved.at(), challan.number(), shipment);
  }

  /**
   * The sale's parcel, delivered at the moment of the order's move to DELIVERED, as its listener marks it (#150). The
   * database allows a second parcel only once the first is no longer on its way, and a listener that is late must not
   * stop the replacement. Once marked, the listener changes nothing.
   */
  private void saleParcelDelivered(OrderId order) {
    UUID sale =
        saleRequests
            .of(order)
            .map(ShipRequest::key)
            .orElseThrow(() -> new IllegalStateException("order " + order.value() + " was shipped without a request"));
    Instant at =
        history
            .deliveredAt(order)
            .orElseThrow(() -> new IllegalStateException("order " + order.value() + " was never delivered"));
    shipping.markDelivered(order, sale, at);
  }
}
