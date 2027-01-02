package com.polluxkart.order.internal;

import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.shared.Money;
import com.polluxkart.shipping.api.Shipment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order as an admin is shown it (#147): everything that its shopper sees, and also the coupon's code, and who made
 * each move of its history with its note, its attempts to pay (#139) and the refunds of their money (#145), and the
 * number of its invoice (#156).
 *
 * @param order as its shopper is shown it, with the same history as {@code history}, without who made each move
 * @param coupon the code that the shopper typed, as the coupon has it. Null for none
 * @param history every move, the oldest first, beginning with the status that the order was placed in
 * @param payments every attempt to pay it online, the oldest first, as payment keeps them. Empty for an order in cash
 * @param refunds every refund of those attempts' money, the oldest first, as payment keeps them
 * @param refundIfCancelled what an admin's cancel would give back now, the same as its refunds (#153): zero for an
 *     order in cash. Null when no admin may cancel the order now
 * @param invoice the number of its GST invoice. Null before it was shipped
 * @param shipRequest how an admin began shipping it (#149). Null until then
 * @param shipment its parcel, once it left (#149). Null until then
 * @param cash who recorded its cash in cash on delivery, and when (#150). Null until then, and for an order paid online
 * @param refundIfSentBack what recording its parcel as come back would give back now, the same as its refunds (#152):
 *     zero for an order in cash. Null when no admin may record that now
 * @param sentBack what came back of each line, in the order of the lines, once its parcel came back (#152). Empty
 *     before
 * @param creditNote the number of the credit note that took its invoice back (#157), such as CN/26-27/000012. Null
 *     before
 * @param returns its return window and the return that it waits for (#151). Null for an order that was never
 *     delivered
 * @param refundIfReturned what accepting its return would give back now (#401): for an order paid online the same as
 *     its refunds, for one in cash its total, the cash that the shop then owes. Null when no admin may accept it now
 * @param returned what came back of each line, in the order of the lines, once its return was accepted, with a refund
 *     (#401) or with a replacement (#403). Empty before
 * @param payback the cash that the shop paid back of a returned order in cash, once an admin recorded it (#402). Null
 *     before, and for an order paid online
 * @param replacing the shipping of its replacement, once it began (#435). Null before, and for an order with none
 * @param consignment what the parcel that an admin may ship now is worth, and whether it needs an e-way bill (#431):
 *     the sale's while the order is packed, the replacement's while it is due. Null while no ship move is allowed
 * @param corrections every correction of the tracking numbers of its parcels (#453), the oldest first. Empty for an
 *     order that never left
 * @param deliveryDays the days that an admin may give as the day of its delivery now (#455): while it, or its
 *     replacement, may be marked delivered. Null otherwise
 */
public record AdminOrder(
    ShownOrder order,
    @Nullable String coupon,
    List<Step> history,
    List<SavedPayment> payments,
    List<SavedRefund> refunds,
    @Nullable Money refundIfCancelled,
    @Nullable String invoice,
    @Nullable ShipRequest shipRequest,
    @Nullable Shipment shipment,
    @Nullable CashCollection cash,
    @Nullable Money refundIfSentBack,
    List<UnitsCheck.Line> sentBack,
    @Nullable String creditNote,
    @Nullable Returns returns,
    @Nullable Money refundIfReturned,
    List<UnitsCheck.Line> returned,
    @Nullable CashPayback payback,
    @Nullable Replacing replacing,
    @Nullable Consignment consignment,
    List<TrackingCorrection> corrections,
    @Nullable DeliveryDays deliveryDays) {

  public AdminOrder {
    Objects.requireNonNull(order, "order");
    history = List.copyOf(history);
    payments = List.copyOf(payments);
    refunds = List.copyOf(refunds);
    sentBack = List.copyOf(sentBack);
    returned = List.copyOf(returned);
    corrections = List.copyOf(corrections);
  }

  /** An order as its own row and history tell of it, before anything of other services is asked. */
  public AdminOrder(ShownOrder order, @Nullable String coupon, List<Step> history) {
    this(
        order, coupon, history, List.of(), List.of(), null, null, null, null, null, null, List.of(), null, null, null,
        List.of(), null, null, null, List.of(), null);
  }

  /**
   * The same order, with its attempts to pay, their refunds, what a cancel now would give back, and the number of its
   * invoice.
   */
  AdminOrder with(
      List<SavedPayment> attempts,
      List<SavedRefund> given,
      @Nullable Money back,
      @Nullable String invoiceNumber) {
    return new AdminOrder(
        order,
        coupon,
        history,
        attempts,
        given,
        back,
        invoiceNumber,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /**
   * The replacement of an order whose return was accepted with one (#435), once it began to ship.
   *
   * @param request how an admin began shipping it. While it is due with one, only the same parcel finishes
   * @param parcel its parcel, once it left. Null before
   * @param challan the number of its delivery challan, such as DC/26-27/000001, once issued. Null before
   */
  public record Replacing(
      @Nullable ShipRequest request, @Nullable Shipment parcel, @Nullable String challan) {}

  /** The same order, with the shipping of its replacement. */
  AdminOrder shippingReplacement(@Nullable Replacing shipped) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        shipped,
        consignment,
        corrections,
        deliveryDays);
  }

  /** The same order, with what the parcel that may be shipped now is worth (#431). */
  AdminOrder consigning(@Nullable Consignment next) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        next,
        corrections,
        deliveryDays);
  }

  /** The same order, with the corrections of its parcels' tracking numbers (#453). */
  AdminOrder corrected(List<TrackingCorrection> made) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        made,
        deliveryDays);
  }

  /**
   * The parcel whose tracking number an admin may correct now (#453): the one on its way, once it left. Null while none
   * is.
   */
  public @Nullable OrderParcel correctableParcel() {
    OrderParcel parcel = OrderParcel.onItsWay(order.status());
    if (parcel == OrderParcel.SALE) {
      return shipment == null ? null : parcel;
    }
    return parcel == null || replacing == null || replacing.parcel() == null ? null : parcel;
  }

  /** The same order, with how its shipping began and its parcel. */
  AdminOrder shipping(@Nullable ShipRequest request, @Nullable Shipment parcel) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        request,
        parcel,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /** The same order, with the record of its cash. */
  AdminOrder collected(@Nullable CashCollection recorded) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        recorded,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /** The same order, with what its coming back would give back, what came back of it, and its credit note (#152). */
  AdminOrder cameBack(@Nullable Money back, List<UnitsCheck.Line> found, @Nullable String creditNoteNumber) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        back,
        found,
        creditNoteNumber,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /**
   * Where a delivered order stands with its return (#151).
   *
   * @param window the days in which a return may be asked for, from its delivery
   * @param open whether a return may be asked for now, by the shop's clock
   * @param asked the return that the order waits for. Null while it waits for none
   */
  public record Returns(ReturnWindow window, boolean open, @Nullable ReturnAsked asked) {

    public Returns {
      Objects.requireNonNull(window, "window");
    }
  }

  /** The same order, with where it stands with its return. */
  AdminOrder returning(@Nullable Returns state) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        state,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /** The same order, with what accepting its return would give back, and what came back of it (#401). */
  AdminOrder accepting(@Nullable Money back, List<UnitsCheck.Line> found) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        back,
        found,
        payback,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /**
   * The same order, with the days that an admin may give as the day of its delivery now (#455): from the day on which
   * its parcel left to today, by this moment. Null while no move that delivers is allowed.
   */
  AdminOrder deliverable(Instant now) {
    OrderStatus at = order.status();
    boolean delivers = allowedMoves().stream().anyMatch(to -> Transitions.delivers(at, to));
    DeliveryDays days =
        delivers
            ? history.stream()
                .filter(step -> step.to() == at)
                .reduce((older, newer) -> newer)
                .map(left -> DeliveryDays.of(left.at(), now))
                .orElse(null)
            : null;
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        payback,
        replacing,
        consignment,
        corrections,
        days);
  }

  /** The same order, with the cash that the shop paid back of it (#402). */
  AdminOrder paidBack(@Nullable CashPayback recorded) {
    return new AdminOrder(
        order,
        coupon,
        history,
        payments,
        refunds,
        refundIfCancelled,
        invoice,
        shipRequest,
        shipment,
        cash,
        refundIfSentBack,
        sentBack,
        creditNote,
        returns,
        refundIfReturned,
        returned,
        recorded,
        replacing,
        consignment,
        corrections,
        deliveryDays);
  }

  /**
   * Whether an admin may record the cash paid back of it now (#402): paid in cash, returned, and its cash owed. The
   * page shows "Record the cash paid back" from this alone.
   */
  public boolean mayRecordPayback() {
    return CashPayback.mayRecord(order.paymentMethod(), order.paymentStatus(), order.status());
  }

  /**
   * Whether an admin may record its cash now (#150): paid in cash, its cash not recorded, and at its shopper. The page
   * shows "Record the cash" from this alone.
   */
  public boolean mayRecordCash() {
    return CashCollection.mayRecord(order.paymentMethod(), order.paymentStatus(), order.status());
  }

  /**
   * The statuses that an admin may move the order to now, in the order of the table (#153). The page shows a button
   * for each action that it has, and decides nothing from rules of its own. Once an admin began shipping a packed
   * order, it moves only to SHIPPED (#149). A return is asked for only while its window is open (#151), and one of an
   * order in cash is accepted, with a refund or with a replacement, only once its cash is recorded (#401, #403).
   */
  public List<OrderStatus> allowedMoves() {
    if (order.status() == OrderStatus.PACKED && shipRequest != null) {
      return List.of(OrderStatus.SHIPPED);
    }
    return Transitions.TABLE.stream()
        .filter(rule -> rule.from() == order.status() && rule.allows(Mover.Kind.ADMIN))
        .map(Transitions.Rule::to)
        .filter(to -> to != OrderStatus.RETURN_REQUESTED || (returns != null && returns.open()))
        .filter(to -> !accepts(to) || AdminReturns.mayAccept(order.paymentMethod(), order.paymentStatus()))
        .toList();
  }

  /** A move that accepts a return, with a refund (#401) or with a replacement (#403). */
  private static boolean accepts(OrderStatus to) {
    return to == OrderStatus.RETURNED || to == OrderStatus.REPLACEMENT_DUE;
  }

  /**
   * One move of the order.
   *
   * @param from null for the first row, the status that the order was placed in
   * @param by the shopper, an admin, or the shop
   * @param note what the mover wrote. Null for none
   * @param reason why an admin cancelled it (#153). Null for every other move
   * @param at when it moved: for a delivery, the moment that the admin pressed
   * @param deliveredOn the day of India on which the courier delivered the parcel, as the admin gave it, for a
   *     delivery (#455). Null for every other move
   */
  public record Step(
      @Nullable OrderStatus from,
      OrderStatus to,
      Mover by,
      @Nullable String note,
      @Nullable CancelReason reason,
      Instant at,
      @Nullable LocalDate deliveredOn) {

    /** The same move, as the shopper's page tells of it: without who made it and the note. */
    public ShownOrder.Step shown() {
      return new ShownOrder.Step(from, to, at, deliveredOn);
    }
  }
}
