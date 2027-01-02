package com.polluxkart.order.internal.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.polluxkart.order.internal.AdminCancellations;
import com.polluxkart.order.internal.AdminDeliveries;
import com.polluxkart.order.internal.AdminListedOrder;
import com.polluxkart.order.internal.AdminOrder;
import com.polluxkart.order.internal.AdminOrderSummary;
import com.polluxkart.order.internal.AdminOrders;
import com.polluxkart.order.internal.AdminPacking;
import com.polluxkart.order.internal.AdminReplacementShipping;
import com.polluxkart.order.internal.AdminReplacements;
import com.polluxkart.order.internal.AdminReturns;
import com.polluxkart.order.internal.AdminSentBack;
import com.polluxkart.order.internal.AdminShipping;
import com.polluxkart.order.internal.AdminTrackingCorrections;
import com.polluxkart.order.internal.Consignment;
import com.polluxkart.order.internal.CancelReason;
import com.polluxkart.order.internal.CashCollection;
import com.polluxkart.order.internal.CashCollections;
import com.polluxkart.order.internal.CashPayback;
import com.polluxkart.order.internal.CashPaybacks;
import com.polluxkart.order.internal.DeliveryDays;
import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.Moved;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderParcel;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaybackAsked;
import com.polluxkart.order.internal.PaybackWay;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.order.internal.ReturnAsked;
import com.polluxkart.order.internal.ReturnReason;
import com.polluxkart.order.internal.UnitsCheck;
import com.polluxkart.order.internal.ShipRequest;
import com.polluxkart.order.internal.ShownOrder;
import com.polluxkart.order.internal.Supply;
import com.polluxkart.order.internal.TrackingCorrection;
import com.polluxkart.order.internal.web.OrderController.DeliverToView;
import com.polluxkart.order.internal.web.OrderController.LineView;
import com.polluxkart.order.internal.web.OrderController.ShipmentView;
import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.PaymentMismatch;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Shipment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every order of the shop, for admins who pack and send them (#147), the cancel of one (#153), packing and shipping it
 * (#149), marking it delivered and recording its cash (#150), recording that its parcel came back (#152), and the
 * cash of a returned order paid back (#402). Each
 * answer names its fields one by one: the list names no person, and the page of one order names whom the parcel goes
 * to.
 */
@RestController
@RequestMapping("/api/v1/admin/orders")
class AdminOrderController {

  private final AdminOrders orders;
  private final AdminCancellations cancellations;
  private final AdminPacking packing;
  private final AdminShipping shipping;
  private final AdminDeliveries deliveries;
  private final CashCollections cash;
  private final CashPaybacks paybacks;
  private final AdminSentBack sentBack;
  private final AdminReturns returns;
  private final AdminReplacements replacements;
  private final AdminReplacementShipping replacementShipping;
  private final AdminTrackingCorrections trackingCorrections;

  AdminOrderController(
      AdminOrders orders,
      AdminCancellations cancellations,
      AdminPacking packing,
      AdminShipping shipping,
      AdminDeliveries deliveries,
      CashCollections cash,
      CashPaybacks paybacks,
      AdminSentBack sentBack,
      AdminReturns returns,
      AdminReplacements replacements,
      AdminReplacementShipping replacementShipping,
      AdminTrackingCorrections trackingCorrections) {
    this.orders = orders;
    this.cancellations = cancellations;
    this.packing = packing;
    this.shipping = shipping;
    this.deliveries = deliveries;
    this.cash = cash;
    this.paybacks = paybacks;
    this.sentBack = sentBack;
    this.returns = returns;
    this.replacements = replacements;
    this.replacementShipping = replacementShipping;
    this.trackingCorrections = trackingCorrections;
  }

  /**
   * The orders that match, 50 at a time unless asked otherwise. Every filter is optional, and all that are given must
   * hold. Between two orders of one moment the id decides, so every order stands on exactly one page.
   *
   * @param number a part of the order's number, in any letters
   * @param shopper the id of the account that placed them
   * @param from the first day, in India
   * @param to the last day, in India, which counts in full
   * @param sort NEWEST or OLDEST first
   * @param page counts from 1. A page behind the last one has no items
   */
  @GetMapping
  ListView searchOrdersAsAdmin(
      @RequestParam(required = false) @Nullable @Size(max = 20) String number,
      @RequestParam(required = false) @Nullable OrderStatus status,
      @RequestParam(required = false) @Nullable PaymentMethod paymentMethod,
      @RequestParam(required = false) @Nullable PaymentStatus paymentStatus,
      @RequestParam(required = false) @Nullable UUID shopper,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @RequestParam(defaultValue = "NEWEST") AdminOrders.Sort sort,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    var filter =
        new AdminOrders.Filter(
            Tidy.text(number),
            status,
            paymentMethod,
            paymentStatus,
            shopper == null ? null : new UserId(shopper),
            from,
            to);
    AdminListedOrder.Page found = orders.find(filter, sort, page, size);
    return new ListView(
        found.items().stream().map(ListedView::of).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  /**
   * The numbers of the dashboard (#163), counted with one query: what waits to be packed, and the orders placed today
   * and in the last seven days, in India, by where each stands now. Each number is the count, or the sum of the totals,
   * of the list of orders with the filters that its fields name. It names no person and no order.
   */
  @GetMapping("/summary")
  SummaryView summarizeOrdersAsAdmin() {
    return SummaryView.of(orders.summary());
  }

  /** One order of any shopper, with whom it goes to. A number that no order has answers 404 {@code order_not_found}. */
  @GetMapping("/{number}")
  View readOrderAsAdmin(@PathVariable String number) {
    return View.of(orders.one(number));
  }

  /**
   * An admin cancels an order that is not shipped yet (#153). The body names the status that their page showed, and
   * the cancel succeeds only while the order is still there. Its stock goes back, every payment of it that Razorpay
   * took is refunded in full, and the shopper gets an email that says why, each once, after the cancel is saved. The
   * same key again answers with the same cancel, also after the order moved on.
   *
   * <p>A status that an admin may not cancel from, such as SHIPPED, answers 409 {@code illegal_transition}, and an
   * order that somebody moved since 409 {@code order_status_changed}. A number that no order has answers 404 {@code
   * order_not_found}. The same key with another reason or note answers 400 {@code move_key_reused}. Nothing changes
   * then.
   */
  @PostMapping("/{number}/cancellation")
  CancelledView cancelOrderAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody CancelAsked asked) {
    Moved moved =
        cancellations.cancel(admin, number, asked.from(), asked.reason(), asked.note(), idempotencyKey);
    return new CancelledView(number, moved.at());
  }

  /**
   * An admin packs a confirmed order (#149). The body names the status that their page showed, and packing succeeds
   * only while the order is still there. From then on its shopper can no longer cancel it. The same key again answers
   * with the same move, also after the order moved on.
   *
   * <p>A status that is not CONFIRMED answers 409 {@code illegal_transition}, and an order that somebody moved since
   * 409 {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}. Nothing changes
   * then.
   */
  @PostMapping("/{number}/packing")
  PackedView packOrderAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody PackAsked asked) {
    Moved moved = packing.pack(admin, number, asked.from(), idempotencyKey);
    return new PackedView(number, moved.at());
  }

  /**
   * An admin ships a packed order with a courier and a tracking number (#149). The GST invoice is issued, the parcel
   * recorded, the units sold and the order moved to SHIPPED, each once, and the shopper gets an email with the link to
   * follow it. The same key again, or another key with the same courier and tracking number, answers with the same
   * shipping, and finishes one that stopped half way.
   *
   * <p>A status that is not PACKED answers 409 {@code illegal_transition}, and an order that somebody moved since 409
   * {@code order_status_changed}. A courier that does not exist answers 404 {@code courier_not_found}, a hidden one 409
   * {@code courier_hidden}, and a tracking number that is not 1 to 40 signs 400 {@code tracking_number_invalid}. While
   * the shop's tax settings could not issue an invoice, 409 {@code invoice_settings_incomplete}, {@code
   * invoice_state_changed} or {@code invoice_numbers_used_up}. A parcel worth the limit of e-way bills or more, tax
   * included, without the number of its e-way bill answers 400 {@code eway_bill_needed}, a number that is not twelve
   * digits 400 {@code eway_bill_number_invalid}, and one that another parcel names 409 {@code eway_bill_number_used}
   * (#431). Once shipping began with another parcel, 409 {@code order_being_shipped}, and the same key with another
   * parcel answers 400 {@code move_key_reused}; the e-way bill number is part of the parcel. Nothing changes then.
   */
  @PostMapping("/{number}/shipment")
  ShippedView shipOrderAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody ShipAsked asked) {
    AdminShipping.Shipped shipped =
        shipping.ship(
            admin,
            number,
            asked.from(),
            new CourierId(asked.courierId()),
            asked.trackingNumber(),
            asked.ewayBillNumber(),
            idempotencyKey);
    return ShippedView.of(shipped);
  }

  /**
   * An admin corrects a mistyped tracking number while its parcel is on its way (#453). The body names the status that
   * their page showed, which names the parcel: SHIPPED the sale's, REPLACEMENT_SHIPPED the replacement's; the number
   * that it showed; and the right one. The correction, its entry in the history of changes and its event are saved
   * under the order's lock, and the parcel is then shown with the right number everywhere. The shopper gets one email
   * with the right link. The same key again answers with the same correction, and a second press that finds the right
   * number there already answers with the correction that put it there, and writes nothing.
   *
   * <p>A status with no parcel on its way answers 409 {@code tracking_not_correctable}, an order that somebody moved
   * since 409 {@code order_status_changed}, and a number that somebody corrected to another since 409 {@code
   * tracking_number_changed}. The number that the page showed answers 400 {@code tracking_number_unchanged}, a number
   * that is not 1 to 40 signs 400 {@code tracking_number_invalid}, and a key of another correction 400 {@code
   * correction_key_reused}. A number that no order has answers 404 {@code order_not_found}. Nothing changes then.
   */
  @PostMapping("/{number}/tracking-number")
  TrackingCorrectedView correctTrackingNumberAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody TrackingCorrectionAsked asked) {
    AdminTrackingCorrections.Corrected corrected =
        trackingCorrections.correct(
            admin, number, asked.from(), asked.was(), asked.trackingNumber(), idempotencyKey);
    return TrackingCorrectedView.of(corrected);
  }

  /**
   * An admin marks a shipped order delivered, once the courier says that the parcel reached its shopper (#150). The
   * body names the status that their page showed, and the day on which the courier delivered it (#455), which the 7
   * days of a return count from. Its parcel is marked delivered and its shopper gets one email, each once, after the
   * move. The same key again answers with the same move, also after the order moved on.
   *
   * <p>A status that is not SHIPPED answers 409 {@code illegal_transition}, and an order that somebody moved since 409
   * {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}, and a key of another
   * move, or of this one with another day, 400 {@code move_key_reused}. A day before the one on which the parcel left
   * answers 400 {@code delivered_before_shipping}, and one after today in India 400 {@code delivered_in_the_future}.
   * Nothing changes then.
   */
  @PostMapping("/{number}/delivery")
  DeliveredView deliverOrderAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody DeliverAsked asked) {
    Moved moved = deliveries.deliver(admin, number, asked.from(), asked.deliveredOn(), idempotencyKey);
    return DeliveredView.of(number, moved);
  }

  /**
   * An admin ships the replacement of an order whose return was accepted with one (#435), with a courier and a tracking
   * number. Its delivery challan is issued, the sale's parcel marked delivered if it was not yet, the replacement's
   * parcel recorded, its units sold and the order moved to REPLACEMENT_SHIPPED, each once, and the shopper gets an email
   * with the link to follow it. Nothing is charged or refunded. The same key again, or another key with the same
   * courier and tracking number, answers with the same shipping, and finishes one that stopped half way.
   *
   * <p>A status that is not REPLACEMENT_DUE answers 409 {@code illegal_transition}, and an order that is not there 409
   * {@code order_status_changed}. A courier that does not exist answers 404 {@code courier_not_found}, a hidden one 409
   * {@code courier_hidden}, and a tracking number that is not 1 to 40 signs 400 {@code tracking_number_invalid}. While
   * no challan could be issued, 404 {@code invoice_not_found}, 409 {@code invoice_taken_back}, {@code
   * invoice_settings_incomplete} or {@code invoice_numbers_used_up}. When the replacement's units were given back and
   * too few are free to hold them again, 409 {@code replacement_out_of_stock}. Its e-way bill is asked for as a sale's
   * (#431): 400 {@code eway_bill_needed}, 400 {@code eway_bill_number_invalid} or 409 {@code eway_bill_number_used}.
   * Once shipping began with another parcel, 409 {@code order_being_shipped}, and the same key with another parcel
   * answers 400 {@code move_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/replacement-shipment")
  ReplacementShippedView shipReplacementAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody ShipAsked asked) {
    AdminReplacementShipping.Shipped shipped =
        replacementShipping.ship(
            admin,
            number,
            asked.from(),
            new CourierId(asked.courierId()),
            asked.trackingNumber(),
            asked.ewayBillNumber(),
            idempotencyKey);
    return ReplacementShippedView.of(shipped);
  }

  /**
   * An admin marks the replacement of an order delivered, once the courier says that it reached its shopper (#435).
   * The body names the status that their page showed, and the day on which the courier delivered it (#455). Its
   * parcel is marked delivered and its shopper gets one email, each once, after the move. The same key again answers
   * with the same move, also after the order moved on.
   *
   * <p>A status that is not REPLACEMENT_SHIPPED answers 409 {@code illegal_transition}, and an order that somebody moved
   * since 409 {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}, and a key of
   * another move, or of this one with another day, 400 {@code move_key_reused}. A day before the one on which the
   * replacement left answers 400 {@code delivered_before_shipping}, and one after today in India 400 {@code
   * delivered_in_the_future}. Nothing changes then.
   */
  @PostMapping("/{number}/replacement-delivery")
  DeliveredView deliverReplacementAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody DeliverAsked asked) {
    Moved moved = deliveries.deliverReplacement(admin, number, asked.from(), asked.deliveredOn(), idempotencyKey);
    return DeliveredView.of(number, moved);
  }

  /**
   * An admin records that the courier paid the shop the cash of an order paid in cash on delivery (#150), once the
   * order reached its shopper. Its payment status becomes COD_COLLECTED, once. The same key again answers with the same
   * record. It has no body: the cash is the order's total.
   *
   * <p>A number that no order has answers 404 {@code order_not_found}. An order paid online answers 409 {@code
   * not_paid_in_cash}, a cash order whose cash somebody recorded already 409 {@code cash_collected_already}, and one
   * that is not delivered 409 {@code order_not_delivered}. A key that recorded another order's cash answers 400 {@code
   * cash_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/cash-collection")
  CashCollectedView recordCashAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey) {
    CashCollection recorded = cash.record(admin, number, idempotencyKey);
    return new CashCollectedView(number, recorded.at());
  }

  /**
   * An admin records that the shop paid back the cash of a returned order paid in cash on delivery (#402), after the
   * money left the shop's bank for the UPI ID or bank account that the shopper gave by phone or email. Its payment
   * becomes REFUNDED, once, and its shopper gets one email, which never names where the money went. The same key with
   * the same details answers with the same record.
   *
   * <p>A number that no order has answers 404 {@code order_not_found}. A field that is missing, out of its form or
   * of the other way answers 400 {@code validation_failed} with the field. An order paid online answers 409 {@code not_paid_in_cash}, one whose payback
   * somebody recorded already 409 {@code cash_paid_back_already}, and one that owes no cash 409 {@code cash_not_owed}.
   * An amount other than the order's total answers 400 {@code payback_amount_wrong}, and a key that recorded another
   * payback, or this one with other details, 400 {@code payback_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/cash-payback")
  CashPaidBackView recordCashPaybackAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody PaybackSent sent) {
    var asked =
        new PaybackAsked(
            new Money(sent.amountPaise()),
            sent.way(),
            sent.upiId(),
            sent.accountNumber(),
            sent.ifsc(),
            sent.reference());
    CashPayback recorded = paybacks.record(admin, number, asked, idempotencyKey);
    return new CashPaidBackView(number, recorded.at());
  }

  /**
   * What the shop sent back of a returned order's cash, as the bank's receipt says it.
   *
   * <p>Spaces at the ends of a field are dropped, and small letters of the IFSC and the reference are taken as
   * capitals. A field that its way needs and is missing, or one of the other way, is a field error.
   *
   * @param amountPaise the whole total of the order, which the shopper paid in cash
   * @param way UPI, or a bank transfer by NEFT, RTGS or IMPS
   * @param upiId for UPI alone, such as name@bank: 2 to 64 letters, digits, dots, dashes or underscores, an @, and 2 to
   *     64 letters or digits
   * @param accountNumber for a bank transfer alone: 9 to 18 digits
   * @param ifsc for a bank transfer alone: the code of the branch, 4 letters, a 0 and 6 letters or digits
   * @param reference the bank's number of the payment, such as a UTR: 6 to 35 letters or digits
   */
  @FitsItsWay
  record PaybackSent(
      @NotNull @Min(1) Long amountPaise,
      @NotNull PaybackWay way,
      @Nullable @Size(max = 200) @Pattern(regexp = "\\s*" + PaybackAsked.UPI_ID + "\\s*") String upiId,
      @Nullable @Size(max = 200) @Pattern(regexp = "\\s*" + PaybackAsked.ACCOUNT_NUMBER + "\\s*") String accountNumber,
      @Nullable @Size(max = 200) @Pattern(regexp = "\\s*" + PaybackAsked.IFSC + "\\s*", flags = Pattern.Flag.CASE_INSENSITIVE)
          String ifsc,
      @NotNull @Size(max = 200) @Pattern(regexp = "\\s*" + PaybackAsked.REFERENCE + "\\s*", flags = Pattern.Flag.CASE_INSENSITIVE)
          String reference) {}

  /**
   * The cash paid back of an order, as it was recorded the first time.
   *
   * @param paidBackAt when it was recorded
   */
  record CashPaidBackView(String number, Instant paidBackAt) {}

  /**
   * What the shop paid back of a returned order in cash, and where it went (#402).
   *
   * @param upiId where a payback by UPI went. Null for a bank transfer, and once forgotten
   * @param accountNumber where a bank transfer went. Null for UPI, and once forgotten
   * @param ifsc the branch of that account. Null for UPI, and once forgotten
   * @param reference the bank's number of the payment
   * @param paidBackBy the admin who recorded it
   * @param forgottenAt when its shopper deleted the account, and where the money went was forgotten. Null before
   */
  record CashPaybackView(
      long amountPaise,
      PaybackWay way,
      @Nullable String upiId,
      @Nullable String accountNumber,
      @Nullable String ifsc,
      String reference,
      UUID paidBackBy,
      Instant paidBackAt,
      @Nullable Instant forgottenAt) {

    static CashPaybackView of(CashPayback payback) {
      CashPayback.Sent sent = payback.sent();
      return new CashPaybackView(
          sent.amount().paise(),
          sent.way(),
          sent.upiId(),
          sent.accountNumber(),
          sent.ifsc(),
          sent.reference(),
          payback.by().value(),
          payback.at(),
          payback.forgottenAt());
    }
  }

  /**
   * An admin records that the courier brought a shipped order back to the shop undelivered (#152, RTO: return to
   * origin), with how many units of each line passed their check and go back on sale. The body names the status that
   * their page showed. Its parcel is marked come back, its invoice is taken back by a credit note, the units back go
   * on sale, every payment of it that Razorpay took is refunded in full, and its shopper gets one email, each once,
   * after the move. The same key again answers with the same move, also after the order moved on.
   *
   * <p>A status that is not SHIPPED answers 409 {@code illegal_transition}, and an order that somebody moved since 409
   * {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}. Units back that are
   * not one number for each line, each from 0 to its quantity, answer 400 {@code units_back_invalid}, and a unit
   * written off without a note 400 {@code write_off_note_needed}. A key of another move, or of this one with other
   * units or another note, answers 400 {@code move_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/return-to-origin")
  SentBackView recordSentBackAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody SendBackAsked asked) {
    Moved moved = sentBack.record(admin, number, asked.from(), asked.unitsBack(), asked.note(), idempotencyKey);
    return new SentBackView(number, moved.at());
  }

  /**
   * An admin records that the shopper of a delivered order asked to return it (#151), within the return window and
   * for one of three reasons. The body names the status that their page showed. The order waits for its return, and
   * its shopper gets one email, after the move, that the shop arranges the way back at its own cost. The same key
   * again answers with the same move, also after the order moved on and after the window ended.
   *
   * <p>A status that is not DELIVERED answers 409 {@code illegal_transition}, and an order that somebody moved since
   * 409 {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}. After the window,
   * a new key answers 409 {@code return_window_over}. A key of another move, or of this one with another reason or
   * another note, answers 400 {@code move_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/return-request")
  ReturnRequestedView recordReturnRequestAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody ReturnRequestAsked asked) {
    Moved moved = returns.ask(admin, number, asked.from(), asked.reason(), asked.note(), idempotencyKey);
    return new ReturnRequestedView(number, moved.at());
  }

  /**
   * A return asked for, as the shopper told the shop.
   *
   * @param from the status that the order's page showed: DELIVERED
   * @param reason why the shopper asks: one of the owner's three reasons (#169)
   * @param note what the shopper said, for the shop. The shopper never sees it. At most 500 characters, counted as a
   *     browser's maxlength counts them
   */
  record ReturnRequestAsked(
      @NotNull OrderStatus from,
      @NotNull ReturnReason reason,
      @Nullable @Size(max = Move.LONGEST_NOTE) String note) {}

  /**
   * A return asked for, as it was recorded the first time.
   *
   * @param askedAt when the order moved to RETURN_REQUESTED
   */
  record ReturnRequestedView(String number, Instant askedAt) {}

  /**
   * An admin declines the return that an order waits for (#151), with the reason, which its shopper reads in an
   * email after the move. The order is delivered again, and nothing else changes. The same key again answers with the
   * same move.
   *
   * <p>A status that is not RETURN_REQUESTED answers 409 {@code illegal_transition}, and an order that somebody moved
   * since 409 {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}. No reason
   * answers 400 {@code move_note_needed}, and a key of another move, or of this one with another reason, 400 {@code
   * move_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/return-decline")
  ReturnDeclinedView declineReturnAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody DeclineAsked asked) {
    Moved moved = returns.decline(admin, number, asked.from(), asked.note(), idempotencyKey);
    return new ReturnDeclinedView(number, moved.at());
  }

  /**
   * A return declined.
   *
   * @param from the status that the order's page showed: RETURN_REQUESTED
   * @param note why, for the shopper, who reads it in an email. Needed, and at most 500 characters
   */
  record DeclineAsked(@NotNull OrderStatus from, @Nullable @Size(max = Move.LONGEST_NOTE) String note) {}

  /**
   * A declined return, as it was declined the first time.
   *
   * @param declinedAt when the order was delivered again
   */
  record ReturnDeclinedView(String number, Instant declinedAt) {}

  /**
   * An admin accepts the return that an order waits for, once the item is back and checked (#401), with how many units
   * of each line passed the check and go back on sale. The body names the status that their page showed. In the move's
   * transaction an order in cash owes its cash back. After the move, its invoice is taken back by a credit note, the
   * units back go on sale, every payment of it that Razorpay took is refunded in full, and its shopper gets one email,
   * each once. The same key again answers with the same move, also after the order moved on.
   *
   * <p>A status that is not RETURN_REQUESTED answers 409 {@code illegal_transition}, and an order that somebody moved
   * since 409 {@code order_status_changed}. A number that no order has answers 404 {@code order_not_found}. Units back
   * that are not one number for each line, each from 0 to its quantity, answer 400 {@code units_back_invalid}, and a
   * unit written off without a note 400 {@code write_off_note_needed}. An order in cash whose cash nobody recorded
   * answers 409 {@code cash_not_recorded}. A key of another move, or of this one with other units or another note,
   * answers 400 {@code move_key_reused}. Nothing changes then.
   */
  @PostMapping("/{number}/return-accept")
  ReturnAcceptedView acceptReturnAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody AcceptAsked asked) {
    Moved moved = returns.accept(admin, number, asked.from(), asked.unitsBack(), asked.note(), idempotencyKey);
    return new ReturnAcceptedView(number, moved.at());
  }

  /**
   * What the admin found in the items of a return.
   *
   * @param from the status that the order's page showed: RETURN_REQUESTED
   * @param unitsBack how many units of each line passed the check and go back on sale, one number for each line in the
   *     order of the lines, each from 0 to the line's quantity
   * @param note why units were written off, for the shop. The shopper never sees it. Needed when any unit is written
   *     off, and at most 500 characters, counted as a browser's maxlength counts them
   */
  record AcceptAsked(
      @NotNull OrderStatus from,
      @NotNull @Size(min = 1, max = 50) List<@Nullable Integer> unitsBack,
      @Nullable @Size(max = Move.LONGEST_NOTE) String note) {}

  /**
   * An accepted return, as it was accepted the first time.
   *
   * @param returnedAt when the order moved to RETURNED
   */
  record ReturnAcceptedView(String number, Instant returnedAt) {}

  /**
   * An admin accepts the return that an order waits for with a replacement of the same item at no charge, in place of
   * a refund (#403), once the item is back and checked, with how many units of each line passed the check and go back
   * on sale. The body is the one of an accept, and names the status that their page showed. Before the move, every
   * unit of the order is held in stock once more for the replacement. Nothing is refunded, no credit note is issued,
   * and the payment stays as it was. After the move, the replacement's units stay held, the units back go on sale, and
   * the shopper gets one email, each once. The same key again answers with the same move, also after the order moved
   * on.
   *
   * <p>A status that is not RETURN_REQUESTED answers 409 {@code illegal_transition}, and an order that somebody moved
   * since 409 {@code order_status_changed}, as does a key whose earlier press was refused. A number that no order has
   * answers 404 {@code order_not_found}. Units back that are not one number for each line, each from 0 to its
   * quantity, answer 400 {@code units_back_invalid}, and a unit written off without a note 400 {@code
   * write_off_note_needed}. Too few units free of any line answer 409 {@code replacement_out_of_stock}, and another
   * press that holds the units of this order's replacement at the moment 409 {@code replacement_in_progress}. An order
   * in cash whose cash nobody recorded answers 409 {@code cash_not_recorded}. A key of another move, or of this one
   * with other units or another note, answers 400 {@code move_key_reused}. Nothing changes then, and nothing stays held.
   */
  @PostMapping("/{number}/return-replacement")
  ReplacementAcceptedView replaceReturnAsAdmin(
      @AuthenticationPrincipal UserId admin,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody AcceptAsked asked) {
    Moved moved = replacements.replace(admin, number, asked.from(), asked.unitsBack(), asked.note(), idempotencyKey);
    return new ReplacementAcceptedView(number, moved.at());
  }

  /**
   * A return accepted with a replacement, as it was accepted the first time.
   *
   * @param acceptedAt when the order moved to REPLACEMENT_DUE
   */
  record ReplacementAcceptedView(String number, Instant acceptedAt) {}

  /**
   * Where a return asked for stands.
   *
   * @param askedAt when it was asked for
   */
  record ReturnAskedView(ReturnReason reason, Instant askedAt) {}

  /**
   * What the admin found in a parcel that came back.
   *
   * @param from the status that the order's page showed: SHIPPED
   * @param unitsBack how many units of each line passed the check and go back on sale, one number for each line in the
   *     order of the lines, each from 0 to the line's quantity
   * @param note why units were written off, for the shop. The shopper never sees it. Needed when any unit is written
   *     off, and at most 500 characters, counted as a browser's maxlength counts them
   */
  record SendBackAsked(
      @NotNull OrderStatus from,
      @NotNull @Size(min = 1, max = 50) List<@Nullable Integer> unitsBack,
      @Nullable @Size(max = Move.LONGEST_NOTE) String note) {}

  /**
   * A parcel that came back, as it was recorded the first time.
   *
   * @param sentBackAt when the order was recorded as come back
   */
  record SentBackView(String number, Instant sentBackAt) {}

  /**
   * What came back of one line of an order whose parcel came back (#152), or whose return was accepted (#401).
   *
   * @param unitsBack the units that passed the check and went back on sale
   * @param unitsWrittenOff the units that failed it, and never go back on sale
   */
  record LineBackView(int unitsBack, int unitsWrittenOff) {

    static LineBackView of(UnitsCheck.Line line) {
      return new LineBackView(line.unitsBack(), line.writtenOff());
    }
  }

  /**
   * What the admin asks to mark delivered.
   *
   * @param from the status that the order's page showed: SHIPPED, or REPLACEMENT_SHIPPED for a replacement (#435)
   * @param deliveredOn the day of India on which the courier delivered it, such as 2027-01-02 (#455): from the day the
   *     parcel left to today. It is asked for always, and never taken from the server's clock, so that a press sent
   *     again after midnight is the same delivery. A day alone: a moment such as 2027-01-02T10:00:00Z is refused, and
   *     not cut to its day in UTC, which is the day before in India from half past six in the evening there
   */
  record DeliverAsked(
      @NotNull OrderStatus from, @NotNull @JsonFormat(lenient = OptBoolean.FALSE) LocalDate deliveredOn) {}

  /**
   * A delivery, as it was marked the first time.
   *
   * @param deliveredAt when the admin marked it delivered, the moment of the press
   * @param deliveredOn the day of India on which the courier delivered it, as the admin gave it (#455)
   */
  record DeliveredView(String number, Instant deliveredAt, LocalDate deliveredOn) {

    static DeliveredView of(String number, Moved moved) {
      return new DeliveredView(number, moved.at(), Objects.requireNonNull(moved.deliveredOn(), "deliveredOn"));
    }
  }

  /**
   * The cash of an order, as it was recorded the first time.
   *
   * @param collectedAt when it was recorded
   */
  record CashCollectedView(String number, Instant collectedAt) {}

  /**
   * Who recorded the cash of an order (#150).
   *
   * @param collectedBy the admin
   */
  record CashCollectionView(UUID collectedBy, Instant collectedAt) {

    static CashCollectionView of(CashCollection collected) {
      return new CashCollectionView(collected.by().value(), collected.at());
    }
  }

  /**
   * What the admin asks to pack.
   *
   * @param from the status that the order's page showed: CONFIRMED
   */
  record PackAsked(@NotNull OrderStatus from) {}

  /**
   * A packing, as it was made the first time.
   *
   * @param packedAt when the order was packed
   */
  record PackedView(String number, Instant packedAt) {}

  /**
   * What the admin asks to ship.
   *
   * @param from the status that the order's page showed: PACKED, or REPLACEMENT_DUE for a replacement (#435)
   * @param courierId one of the couriers that the shop offers for new parcels
   * @param trackingNumber the number that the courier gave the parcel, 1 to 40 signs
   * @param ewayBillNumber the twelve digits of its e-way bill, spaces and dashes aside (#431). Needed for a parcel worth
   *     the limit of e-way bills or more, and taken below it too
   */
  record ShipAsked(
      @NotNull OrderStatus from,
      @NotNull UUID courierId,
      @NotBlank @Size(max = 40) String trackingNumber,
      @Nullable @Size(max = 20) String ewayBillNumber) {}

  /**
   * What an admin's page sends to correct a parcel's tracking number (#453).
   *
   * @param from the status that the page showed: SHIPPED for the sale's parcel, REPLACEMENT_SHIPPED for the
   *     replacement's
   * @param was the tracking number that the page showed
   * @param trackingNumber the right one, as the admin typed it
   */
  record TrackingCorrectionAsked(
      @NotNull OrderStatus from,
      @NotBlank @Size(max = 40) String was,
      @NotBlank @Size(max = 40) String trackingNumber) {}

  /**
   * A correction of a tracking number, as it was made (#453).
   *
   * @param parcel the sale's or the replacement's
   * @param correctedAt when it was made
   * @param shipment the parcel, as its shopper is shown it now, with the right number and its link
   */
  record TrackingCorrectedView(String number, OrderParcel parcel, Instant correctedAt, ShipmentView shipment) {

    static TrackingCorrectedView of(AdminTrackingCorrections.Corrected corrected) {
      return new TrackingCorrectedView(
          corrected.number(),
          corrected.correction().parcel(),
          corrected.correction().at(),
          ShipmentView.of(corrected.parcel()));
    }
  }

  /**
   * One correction of a parcel's tracking number, as the history of the order's page lists it (#453).
   *
   * @param parcel the sale's or the replacement's
   * @param from the number before
   * @param to the right number
   * @param byId the admin who corrected it
   */
  record TrackingCorrectionView(OrderParcel parcel, String from, String to, UUID byId, Instant at) {

    static TrackingCorrectionView of(TrackingCorrection made) {
      return new TrackingCorrectionView(made.parcel(), made.from(), made.to(), made.by().value(), made.at());
    }
  }

  /**
   * A shipping, as it was made the first time.
   *
   * @param shippedAt when the order was shipped
   * @param invoiceNumber the number of its GST invoice, such as PK/26-27/000123
   * @param shipment the parcel, as its shopper is shown it
   */
  record ShippedView(String number, Instant shippedAt, String invoiceNumber, ShipmentView shipment) {

    static ShippedView of(AdminShipping.Shipped shipped) {
      return new ShippedView(
          shipped.number(), shipped.shippedAt(), shipped.invoiceNumber(), ShipmentView.of(shipped.shipment()));
    }
  }

  /**
   * A shipping of a replacement, as it was made the first time (#435).
   *
   * @param shippedAt when the replacement was shipped
   * @param challanNumber the number of its delivery challan, such as DC/26-27/000001
   * @param shipment the replacement's parcel, as its shopper is shown it
   */
  record ReplacementShippedView(String number, Instant shippedAt, String challanNumber, ShipmentView shipment) {

    static ReplacementShippedView of(AdminReplacementShipping.Shipped shipped) {
      return new ReplacementShippedView(
          shipped.number(), shipped.shippedAt(), shipped.challanNumber(), ShipmentView.of(shipped.shipment()));
    }
  }

  /**
   * How an admin began shipping an order (#149), which only the same parcel finishes.
   *
   * @param courierId the courier that was chosen
   * @param trackingNumber as it was typed, tidied
   * @param ewayBillNumber the twelve digits of its e-way bill (#431). Null for a parcel asked without one
   * @param askedBy the admin who began
   */
  record ShipRequestView(
      UUID courierId, String trackingNumber, @Nullable String ewayBillNumber, UUID askedBy, Instant askedAt) {

    static ShipRequestView of(ShipRequest request) {
      return new ShipRequestView(
          request.courier().value(),
          request.trackingNumber(),
          request.ewayBillNumber(),
          request.askedBy().value(),
          request.askedAt());
    }
  }

  /**
   * What the parcel that an admin may ship now is worth, as Rule 138 of the CGST Rules counts it (#431).
   *
   * @param valuePaise for a sale the order's total; for a replacement its goods with the GST that the invoice charged
   * @param ewayBillNeeded whether it leaves only with the number of its e-way bill: worth the shop's limit or more
   */
  record ConsignmentView(long valuePaise, boolean ewayBillNeeded) {

    static ConsignmentView of(Consignment consignment) {
      return new ConsignmentView(consignment.value().paise(), consignment.needsEwayBill());
    }
  }

  /**
   * What the admin asks to cancel.
   *
   * @param from the status that the order's page showed: CONFIRMED or PACKED
   * @param reason why, which the shopper's email tells them in their own words
   * @param note the admin's own words, for the shop. The shopper never sees them. At most 500 characters, counted as a
   *     browser's maxlength counts them
   */
  record CancelAsked(
      @NotNull OrderStatus from,
      @NotNull CancelReason reason,
      @NotBlank @Size(max = Move.LONGEST_NOTE) String note) {}

  /**
   * A cancel, as it was made the first time.
   *
   * @param cancelledAt when the order was cancelled
   */
  record CancelledView(String number, Instant cancelledAt) {}

  /**
   * @param toPack the confirmed orders, whenever they were placed: {@code ?status=CONFIRMED}
   * @param packed the packed orders, whenever they were placed, which wait for the courier: {@code ?status=PACKED}
   * @param cashToCome the delivered orders in cash whose cash no admin has recorded yet:
   *     {@code ?status=DELIVERED&paymentStatus=COD_PENDING}
   * @param placedToday the orders placed today, in India: {@code ?from=&to=}, both this day
   * @param placedInSevenDays the orders placed today and in the six days before it
   */
  record SummaryView(
      ToPackView toPack,
      ForTheCourierView packed,
      CashToComeView cashToCome,
      PlacedView placedToday,
      PlacedView placedInSevenDays) {

    static SummaryView of(AdminOrderSummary summary) {
      var toPack = summary.toPack();
      var toCome = summary.cashToCome();
      return new SummaryView(
          new ToPackView(toPack.orders(), toPack.inCash(), toPack.cashToCollect().paise()),
          new ForTheCourierView(summary.packed().orders()),
          new CashToComeView(toCome.orders(), toCome.total().paise()),
          PlacedView.of(summary.today()),
          PlacedView.of(summary.sevenDays()));
    }
  }

  /**
   * @param orders confirmed: paid online, or to be paid in cash at the door
   * @param inCash those of them to be paid in cash at the door: {@code ?status=CONFIRMED&paymentStatus=COD_PENDING}
   * @param cashToCollectPaise what the couriers collect for those, GST included
   */
  record ToPackView(long orders, long inCash, long cashToCollectPaise) {}

  /** @param orders packed and not shipped yet */
  record ForTheCourierView(long orders) {}

  /**
   * @param orders delivered, and paid in cash at the door, whose cash has not come from the courier yet
   * @param totalPaise what the couriers collected for those, GST included
   */
  record CashToComeView(long orders, long totalPaise) {}

  /**
   * The orders placed from one day to another, in India, both counted in full: {@code ?from=&to=}. Every order counts,
   * whatever happened to it since, with the total that its shopper pays as it was placed.
   *
   * @param totalPaise what their shoppers pay together, GST, delivery and the fee for cash included
   * @param byStatus the same orders by where each stands now, in the order of the lifecycle, and only the statuses
   *     that some order has. Together they make orders and totalPaise
   */
  record PlacedView(LocalDate from, LocalDate to, long orders, long totalPaise, List<StatusCountView> byStatus) {

    static PlacedView of(AdminOrderSummary.Placed placed) {
      return new PlacedView(
          placed.from(),
          placed.to(),
          placed.orders(),
          placed.total().paise(),
          placed.byStatus().stream()
              .map(one -> new StatusCountView(one.status(), one.orders(), one.total().paise()))
              .toList());
    }
  }

  /**
   * The orders of one status in a period: {@code ?from=&to=&status=}.
   *
   * @param totalPaise what their shoppers pay together, GST included
   */
  record StatusCountView(OrderStatus status, long orders, long totalPaise) {}

  /**
   * @param page counts from 1, as asked
   * @param totalItems how many orders match in all
   * @param totalPages 0 when none matches
   */
  record ListView(List<ListedView> items, int page, int size, long totalItems, int totalPages) {}

  /**
   * One order in the list, as it was saved. It names no person.
   *
   * @param number such as PK2612-00042, which leads to the order's page
   * @param units how many things the lines hold together
   * @param totalPaise what the shopper pays, GST included
   * @param lines how many lines the order has
   * @param first the first line, in the order of the cart
   */
  record ListedView(
      String number,
      Instant placedAt,
      OrderStatus status,
      PaymentMethod paymentMethod,
      PaymentStatus paymentStatus,
      int units,
      long totalPaise,
      int lines,
      FirstView first) {

    static ListedView of(AdminListedOrder order) {
      var first = order.first();
      return new ListedView(
          order.number(),
          order.placedAt(),
          order.status(),
          order.paymentMethod(),
          order.paymentStatus(),
          order.units(),
          order.total().paise(),
          order.lines(),
          new FirstView(
              first.name(), first.brand(), first.choices(), OrderController.PictureView.of(first.picture())));
    }
  }

  /**
   * The first line of an order, as it was sold. Its product may have changed or gone since.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the version's first picture when the order was placed, or null when it had none
   */
  record FirstView(String name, String brand, String choices, OrderController.@Nullable PictureView picture) {}

  /**
   * One order with everything that is needed to pack and send it. Every amount is in paise, GST included, as the order
   * saved it, and the fields that its shopper's page has mean the same here.
   *
   * @param number such as PK2612-00042
   * @param shopperId the account that placed it, whose name the website asks for
   * @param lines in the order of the cart
   * @param units how many things the lines hold together
   * @param goodsPaise the lines before any discount
   * @param couponCode the code of the coupon that took the discount off. Null for none
   * @param discountPaise what the coupon took off. 0 for none
   * @param deliveryFeePaise 0 when delivery is free
   * @param cashFeePaise what paying in cash added. 0 for none, and for an order paid online
   * @param totalPaise what the shopper pays: the goods less the discount, the delivery fee and the fee for cash
   * @param supply whether the GST is CGST and SGST, or IGST
   * @param deliverTo whom the parcel goes to, as the address was when the order was placed
   * @param fewestDays from the order to the door, as the checkout promised
   * @param mostDays never fewer than fewestDays
   * @param history every move, the oldest first, beginning with the status that the order was placed in
   * @param payments every attempt to pay it online, the oldest first. Empty for an order in cash
   * @param refunds every refund of those attempts' money, the oldest first (#145)
   * @param allowedMoves the statuses that an admin may move it to now, in the order of the table of moves (#153)
   * @param refundIfCancelledPaise what a cancel now would give back, every payment that Razorpay took but one that
   *     went back as paid twice: 0 for an order in cash. Null while no admin may cancel it
   * @param invoiceNumber such as PK/26-27/000123, once the order has its GST invoice (#156). Null before it was shipped
   * @param shipRequest how an admin began shipping it (#149). Null until then. While it is packed with one, only the
   *     same courier and tracking number finish the shipping
   * @param shipment its parcel, once it left (#149). Null until then
   * @param mayRecordCash whether an admin may record its cash now (#150): paid in cash, its cash not recorded, and
   *     delivered, also with a return asked for or accepted
   * @param cashCollection who recorded its cash and when (#150). Null until then, and for an order paid online
   * @param refundIfSentBackPaise what recording its parcel as come back would give back now, the same sum as a cancel
   *     (#152): 0 for an order in cash. Null while no admin may record that
   * @param sentBack what came back of each line, in the order of the lines, once its parcel came back (#152). Null
   *     before
   * @param creditNoteNumber such as CN/26-27/000012, once a credit note took its invoice back (#157). Null before
   * @param returnLastDay the last day of India on which a return may be asked for, such as 2027-01-09, once it was
   *     delivered (#151). Null before
   * @param returnWindowOpen whether a return may be asked for now, by the shop's clock. False before delivery
   * @param returnAsked the return that the order waits for, while it is RETURN_REQUESTED. Null otherwise
   * @param refundIfReturnedPaise what accepting its return would give back now (#401): for an order paid online the
   *     same sum as a cancel, for one in cash its total, the cash that the shop then owes. Null while no admin may
   *     accept it
   * @param returned what came back of each line, in the order of the lines, once its return was accepted (#401). Null
   *     before
   * @param mayRecordPayback whether an admin may record the cash paid back of it now (#402): paid in cash, returned,
   *     and its cash owed
   * @param cashPayback what the shop paid back of its cash, and where it went (#402). Null until then, and for an
   *     order paid online
   * @param replacementShipRequest how an admin began shipping its replacement (#435). Null until then. While its
   *     replacement is due with one, only the same courier and tracking number finish the shipping
   * @param replacementShipment the replacement's parcel, once it left (#435). Null until then
   * @param challanNumber such as DC/26-27/000001, the delivery challan that its replacement left with (#435). Null
   *     before
   * @param consignment what the parcel that an admin may ship now is worth (#431): the sale's while it is packed, the
   *     replacement's while it is due. Null while no ship move is allowed
   * @param trackingCorrections every correction of its parcels' tracking numbers, the oldest first (#453)
   * @param correctableParcel the parcel whose tracking number an admin may correct now, the one on its way (#453). Null
   *     while none is
   * @param deliveryDays the days that an admin may give now as the day on which the courier delivered it, or its
   *     replacement (#455): from the day the parcel left to today in India. Null while no admin may mark it delivered
   */
  record View(
      String number,
      Instant placedAt,
      OrderStatus status,
      PaymentMethod paymentMethod,
      PaymentStatus paymentStatus,
      UUID shopperId,
      List<LineView> lines,
      int units,
      long goodsPaise,
      @Nullable String couponCode,
      long discountPaise,
      long deliveryFeePaise,
      long cashFeePaise,
      long totalPaise,
      Supply supply,
      long cgstPaise,
      long sgstPaise,
      long igstPaise,
      DeliverToView deliverTo,
      int fewestDays,
      int mostDays,
      List<StepView> history,
      List<AttemptView> payments,
      List<RefundView> refunds,
      List<OrderStatus> allowedMoves,
      @Nullable Long refundIfCancelledPaise,
      @Nullable String invoiceNumber,
      @Nullable ShipRequestView shipRequest,
      @Nullable ShipmentView shipment,
      boolean mayRecordCash,
      @Nullable CashCollectionView cashCollection,
      @Nullable Long refundIfSentBackPaise,
      @Nullable List<LineBackView> sentBack,
      @Nullable String creditNoteNumber,
      @Nullable LocalDate returnLastDay,
      boolean returnWindowOpen,
      @Nullable ReturnAskedView returnAsked,
      @Nullable Long refundIfReturnedPaise,
      @Nullable List<LineBackView> returned,
      boolean mayRecordPayback,
      @Nullable CashPaybackView cashPayback,
      @Nullable ShipRequestView replacementShipRequest,
      @Nullable ShipmentView replacementShipment,
      @Nullable String challanNumber,
      @Nullable ConsignmentView consignment,
      List<TrackingCorrectionView> trackingCorrections,
      @Nullable OrderParcel correctableParcel,
      @Nullable DeliveryDaysView deliveryDays) {

    static View of(AdminOrder found) {
      Money back = found.refundIfCancelled();
      Money backIfSentBack = found.refundIfSentBack();
      Money backIfReturned = found.refundIfReturned();
      ShownOrder order = found.order();
      ShipRequest request = found.shipRequest();
      Shipment parcel = found.shipment();
      CashCollection collected = found.cash();
      AdminOrder.Returns returns = found.returns();
      ReturnAsked asked = returns == null ? null : returns.asked();
      AdminOrder.Replacing replacing = found.replacing();
      ShipRequest replacementRequest = replacing == null ? null : replacing.request();
      Shipment replacementParcel = replacing == null ? null : replacing.parcel();
      Consignment next = found.consignment();
      var to = order.deliverTo();
      return new View(
          order.number(),
          order.placedAt(),
          order.status(),
          order.paymentMethod(),
          order.paymentStatus(),
          order.shopper().value(),
          order.lines().stream().map(LineView::of).toList(),
          order.units(),
          order.goods().paise(),
          found.coupon(),
          order.discount().paise(),
          order.deliveryFee().paise(),
          order.cashFee().paise(),
          order.total().paise(),
          order.supply(),
          order.cgst().paise(),
          order.sgst().paise(),
          order.igst().paise(),
          new DeliverToView(
              to.name(),
              to.phone(),
              to.line1(),
              to.line2(),
              to.landmark(),
              to.city(),
              to.state(),
              to.pincode(),
              to.district()),
          order.fewestDays(),
          order.mostDays(),
          found.history().stream().map(StepView::of).toList(),
          found.payments().stream().map(AttemptView::of).toList(),
          found.refunds().stream().map(RefundView::of).toList(),
          found.allowedMoves(),
          back == null ? null : back.paise(),
          found.invoice(),
          request == null ? null : ShipRequestView.of(request),
          parcel == null ? null : ShipmentView.of(parcel),
          found.mayRecordCash(),
          collected == null ? null : CashCollectionView.of(collected),
          backIfSentBack == null ? null : backIfSentBack.paise(),
          found.sentBack().isEmpty() ? null : found.sentBack().stream().map(LineBackView::of).toList(),
          found.creditNote(),
          returns == null ? null : returns.window().lastDay(),
          returns != null && returns.open(),
          asked == null ? null : new ReturnAskedView(asked.reason(), asked.at()),
          backIfReturned == null ? null : backIfReturned.paise(),
          found.returned().isEmpty() ? null : found.returned().stream().map(LineBackView::of).toList(),
          found.mayRecordPayback(),
          found.payback() == null ? null : CashPaybackView.of(found.payback()),
          replacementRequest == null ? null : ShipRequestView.of(replacementRequest),
          replacementParcel == null ? null : ShipmentView.of(replacementParcel),
          replacing == null ? null : replacing.challan(),
          next == null ? null : ConsignmentView.of(next),
          found.corrections().stream().map(TrackingCorrectionView::of).toList(),
          found.correctableParcel(),
          found.deliveryDays() == null ? null : DeliveryDaysView.of(found.deliveryDays()));
    }
  }

  /**
   * The days that an admin may give as the day of a delivery now (#455), which the window of "Mark as delivered"
   * offers: the first is the day the parcel left, and the last is today in India, the field's first choice.
   *
   * @param earliest such as 2026-12-30
   * @param latest today in India, such as 2027-01-02
   */
  record DeliveryDaysView(LocalDate earliest, LocalDate latest) {

    static DeliveryDaysView of(DeliveryDays days) {
      return new DeliveryDaysView(days.earliest(), days.latest());
    }
  }

  /**
   * One refund of an attempt's money (#145).
   *
   * @param attempt the attempt whose money goes back, counted from 1
   * @param razorpayRefundId by which the owner finds the refund at Razorpay. Null until Razorpay made it
   * @param endedAt when it was processed, failed or refused. Null until then
   */
  record RefundView(
      int attempt,
      long amountPaise,
      RefundReason reason,
      RefundStatus status,
      Instant requestedAt,
      @Nullable String razorpayRefundId,
      @Nullable Instant endedAt) {

    static RefundView of(SavedRefund refund) {
      return new RefundView(
          refund.attempt(),
          refund.amount().paise(),
          refund.reason(),
          refund.status(),
          refund.requestedAt(),
          refund.razorpayRefundId(),
          refund.endedAt());
    }
  }

  /**
   * One attempt to pay an order online (#139).
   *
   * @param attempt counts the order's attempts from 1
   * @param amountPaise what the shop asked for: the order's total
   * @param razorpayOrderId by which Razorpay knows the attempt. Null when Razorpay did not create it
   * @param razorpayPaymentId by which the owner finds the payment at Razorpay. Null until the shopper paid
   * @param capturedAt when the shop learned that the money is taken. Null until then
   * @param mismatch what was not as asked. Null for none
   */
  record AttemptView(
      int attempt,
      AttemptStatus status,
      long amountPaise,
      Instant startedAt,
      @Nullable String razorpayOrderId,
      @Nullable String razorpayPaymentId,
      @Nullable Instant capturedAt,
      @Nullable MismatchView mismatch) {

    static AttemptView of(SavedPayment payment) {
      PaymentMismatch wrong = payment.mismatch();
      return new AttemptView(
          payment.attempt(),
          payment.status(),
          payment.amount().paise(),
          payment.startedAt(),
          payment.razorpayOrderId(),
          payment.razorpayPaymentId(),
          payment.capturedAt(),
          wrong == null ? null : new MismatchView(wrong.kind(), wrong.paise(), wrong.currency(), wrong.at()));
    }
  }

  /**
   * A payment that is not what the shop asked for.
   *
   * @param takenPaise what Razorpay said that it took, in the smallest unit of its currency
   * @param currency such as INR
   */
  record MismatchView(PaymentMismatch.Kind kind, long takenPaise, String currency, Instant at) {}

  /**
   * One move of an order, with who made it.
   *
   * @param from null for the first, the status that the order was placed in
   * @param to the status that the order took
   * @param by SHOPPER, ADMIN or SYSTEM, the shop itself
   * @param byId the account of the shopper or the admin. Null for the shop
   * @param note what the mover wrote. Null for none
   * @param reason why an admin cancelled it (#153). Null for every other move
   * @param at when it happened: for a delivery, when the admin recorded it
   * @param deliveredOn the day of India on which the courier delivered the parcel, as the admin gave it, such as
   *     2027-01-02, for a delivery (#455). Null for every other move
   */
  record StepView(
      @Nullable OrderStatus from,
      OrderStatus to,
      Mover.Kind by,
      @Nullable UUID byId,
      @Nullable String note,
      @Nullable CancelReason reason,
      Instant at,
      @Nullable LocalDate deliveredOn) {

    static StepView of(AdminOrder.Step step) {
      UserId mover = step.by().user();
      return new StepView(
          step.from(),
          step.to(),
          step.by().kind(),
          mover == null ? null : mover.value(),
          step.note(),
          step.reason(),
          step.at(),
          step.deliveredOn());
    }
  }
}
