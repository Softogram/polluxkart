package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.order.internal.persistence.Consignments;
import com.polluxkart.order.internal.persistence.OrderBook;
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
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * An admin ships a packed order with a courier and a tracking number (#149). The order service first writes its ship
 * request under the order's lock, so that from then on the order moves only to SHIPPED; then, with no transaction open,
 * the invoice is issued, the shipment recorded, the units sold and the order moved, each safe to repeat. A failure
 * after the request leaves an order that the same parcel finishes. A parcel worth the limit of e-way bills or more
 * leaves only with the number of its e-way bill, which is part of the parcel (#431). The designs:
 * docs/design/low-level/issue-149-pack-and-ship.md and docs/design/low-level/issue-431-e-way-bills.md.
 */
@Service
public class AdminShipping {

  private static final Logger LOG = LoggerFactory.getLogger(AdminShipping.class);

  private final OrderBook book;
  private final ShipRequests requests;
  private final Consignments consignments;
  private final StatusHistory history;
  private final OrderStates states;
  private final InvoiceApi invoices;
  private final ShippingApi shipping;
  private final InventoryApi inventory;
  private final Clock clock;
  private final TransactionTemplate transaction;

  AdminShipping(
      OrderBook book,
      ShipRequests requests,
      Consignments consignments,
      StatusHistory history,
      OrderStates states,
      InvoiceApi invoices,
      ShippingApi shipping,
      InventoryApi inventory,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.requests = requests;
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
   * What a shipping gives: the move, the invoice and the parcel.
   *
   * @param invoiceNumber such as PK/26-27/000123
   */
  public record Shipped(String number, Instant shippedAt, String invoiceNumber, Shipment shipment) {}

  /**
   * Ships the order, or finishes a shipping of the same parcel that began before, also with another key, or answers
   * with what this key did before. Call it with no transaction open.
   *
   * @param from the status that the admin's page showed. Shipping begins only while the order is still there
   * @param typedNumber the tracking number as the admin typed it
   * @param typedEwayBill the e-way bill number as the admin typed it, or none
   * @param key the page's own, one for each dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not PACKED, before anything is read;
   *     {@code order_not_found}; {@code courier_not_found}, {@code courier_hidden} or {@code tracking_number_invalid}
   *     for a parcel that cannot leave; {@code eway_bill_number_invalid}, {@code eway_bill_needed} or {@code
   *     eway_bill_number_used} for its e-way bill; {@code invoice_settings_incomplete}, {@code invoice_state_changed} or {@code
   *     invoice_numbers_used_up} while no invoice could be issued; {@code order_status_changed} when somebody moved the
   *     order since; {@code order_being_shipped} when shipping began with another parcel; {@code move_key_reused} for
   *     this key with another parcel. Nothing changed then, but for the invoice's three: when they come after the
   *     request, the request stays, and the same parcel finishes the shipping once they are mended
   */
  public Shipped ship(
      UserId admin,
      String number,
      OrderStatus from,
      CourierId courier,
      String typedNumber,
      @Nullable String typedEwayBill,
      UUID key) {
    if (Transitions.allowed(from, OrderStatus.SHIPPED, Mover.Kind.ADMIN).isEmpty()) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin does not ship from " + from);
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    ShipRequest request = requests.of(order).orElse(null);
    if (request == null) {
      request = begin(order, admin, from, courier, typedNumber, typedEwayBill, key);
    }
    requireSameParcel(request, order, courier, Tidy.text(typedNumber), EwayBillNumber.tidy(typedEwayBill), key);
    return finish(request, number);
  }

  /**
   * Checks what can be checked before the request, so that a refusal leaves an order that can still be cancelled, and
   * writes the request. Answers with the request that another press wrote first, if one did.
   */
  private ShipRequest begin(
      OrderId order,
      UserId admin,
      OrderStatus from,
      CourierId courier,
      String typedNumber,
      @Nullable String typedEwayBill,
      UUID key) {
    Parcel parcel = shipping.checkParcel(courier, typedNumber);
    String ewayBill = EwayBillNumber.checked(typedEwayBill);
    consignments.ofSale(order).requireEwayBill(ewayBill);
    ShippingInvoice.Stored stored = storedOf(order);
    invoices.requireIssuable(order, stored.shop());
    // Built now too, so that an order that does not add up to an invoice is refused before it can only be shipped.
    ShippingInvoice.of(order, stored);
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var asked = new ShipRequest(order, key, parcel.courier(), parcel.trackingNumber(), ewayBill, admin, at);
    return Objects.requireNonNull(transaction.execute(status -> written(asked, from)));
  }

  /** Under the order's lock: the request of another press, or this one, written while the order is as the page saw. */
  private ShipRequest written(ShipRequest asked, OrderStatus from) {
    var held =
        history
            .hold(asked.order())
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
    // A statement of its own, after the lock, so that it reads a request that was saved while this one waited.
    Optional<ShipRequest> first = requests.of(asked.order());
    if (first.isPresent()) {
      return first.get();
    }
    if (held.status() != from) {
      throw new ServiceException(
          OrderErrorCode.ORDER_STATUS_CHANGED, "the order is " + held.status() + ", not " + from + " as the page saw");
    }
    requests.write(asked);
    LOG.atInfo()
        .addKeyValue("event", "order_shipping_began")
        .addKeyValue("orderId", asked.order().value())
        .addKeyValue("courierId", asked.courier().value())
        .log("an admin began shipping an order");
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
    OrderStatus now = book.payable(order).map(PayableOrder::status).orElse(OrderStatus.PACKED);
    if (now == OrderStatus.PACKED) {
      throw new ServiceException(OrderErrorCode.ORDER_BEING_SHIPPED, "shipping began with another parcel");
    }
    throw new ServiceException(OrderErrorCode.ORDER_STATUS_CHANGED, "the order is " + now + " already");
  }

  /** The four steps after the request, with no transaction open, each a repeat when it was done before. */
  private Shipped finish(ShipRequest request, String number) {
    OrderId order = request.order();
    IssueInvoice asked = ShippingInvoice.of(order, storedOf(order));
    IssuedInvoice invoice = invoices.issue(asked);
    Shipment shipment = shipping.record(new RecordShipment(order, request.parcel(), request.key()));
    PayableOrder payable =
        book.payable(order).orElseThrow(() -> new IllegalStateException("order " + number + " has gone"));
    ReservationMove consumed = inventory.consume(payable.reservation());
    if (consumed.outcome() != MoveOutcome.DONE && consumed.status() != ReservationStatus.CONSUMED) {
      LOG.atError()
          .addKeyValue("event", "shipped_stock_not_consumed")
          .addKeyValue("orderId", order.value())
          .addKeyValue("reservationStatus", consumed.status().name())
          .log("the stock of an order that is being shipped is not held for it");
      throw new IllegalStateException("the reservation of order " + number + " is " + consumed.status());
    }
    Moved moved =
        states.move(
            new Move(
                order, OrderStatus.PACKED, OrderStatus.SHIPPED, Mover.admin(request.askedBy()), null, request.key()));
    LOG.atInfo()
        .addKeyValue("event", "order_shipped")
        .addKeyValue("orderId", order.value())
        .addKeyValue("invoiceNumber", invoice.number())
        .log("an order was shipped");
    return new Shipped(number, moved.at(), invoice.number(), shipment);
  }

  private ShippingInvoice.Stored storedOf(OrderId order) {
    return requests
        .forInvoice(order)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
  }
}
