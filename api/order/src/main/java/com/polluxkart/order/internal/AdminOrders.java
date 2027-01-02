package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.CollectedCash;
import com.polluxkart.order.internal.persistence.Consignments;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrdersForAdmins;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Every order of the shop, for admins who pack and send them (#147). It reads only: the moves of an order are
 * {@link OrderStates}'s. Only the controller of {@code /api/v1/admin/orders} may use it, which a test of the code's
 * shape checks, because any other caller would be a second way to every shopper's address.
 */
@Service
public class AdminOrders {

  /** Which order of the list comes first. Two of one moment follow their ids, in the same direction. */
  public enum Sort {
    NEWEST,
    /** For packing: the order that came first is packed first. */
    OLDEST
  }

  /**
   * What to look for. Every part is optional, and all that are given must hold.
   *
   * @param number a part of the order's number, in any letters. {@code %} and {@code _} mean themselves
   * @param shopper the account that placed the orders
   * @param from the first day, in India
   * @param to the last day, in India, which counts in full. Before {@code from}, nothing matches
   */
  public record Filter(
      @Nullable String number,
      @Nullable OrderStatus status,
      @Nullable PaymentMethod paymentMethod,
      @Nullable PaymentStatus paymentStatus,
      @Nullable UserId shopper,
      @Nullable LocalDate from,
      @Nullable LocalDate to) {

    /** The days that a date can name here, so that no day overflows the moments of the database. */
    static final LocalDate FIRST = LocalDate.of(2000, 1, 1);

    static final LocalDate LAST = LocalDate.of(9999, 12, 30);

    /** No filter: every order. */
    public static Filter none() {
      return new Filter(null, null, null, null, null, null, null);
    }

    /** The orders placed from one day to another, in India, both counted in full. */
    public static Filter placed(LocalDate from, LocalDate to) {
      return new Filter(null, null, null, null, null, from, to);
    }

    /** The first moment that matches: midnight in India at the start of {@code from}. Null for no {@code from}. */
    public @Nullable Instant since() {
      return from == null ? null : startInIndia(from);
    }

    /** The first moment that no longer matches: midnight in India after {@code to}. Null for no {@code to}. */
    public @Nullable Instant until() {
      return to == null ? null : startInIndia(within(to).plusDays(1));
    }

    private static Instant startInIndia(LocalDate day) {
      return within(day).atStartOfDay(OrderNumber.INDIA).toInstant();
    }

    private static LocalDate within(LocalDate day) {
      return day.isBefore(FIRST) ? FIRST : day.isAfter(LAST) ? LAST : day;
    }
  }

  /** The period of the dashboard that is longer than a day: today and the six days before it (#163). */
  public static final int SEVEN_DAYS = 7;

  private final OrdersForAdmins orders;
  private final PaymentDataApi payments;
  private final PaymentApi money;
  private final LatePaymentBook late;
  private final OrderInvoices invoices;
  private final ShipRequests requests;
  private final ReplacementShipRequests replacements;
  private final ShippingApi shipping;
  private final CollectedCash collected;
  private final CashPaybackBook paybacks;
  private final SentBackLines sentBack;
  private final ReturnedLines returned;
  private final ReturnWindows returns;
  private final Consignments consignments;
  private final TrackingCorrections corrections;
  private final Clock clock;

  AdminOrders(
      OrdersForAdmins orders,
      PaymentDataApi payments,
      PaymentApi money,
      LatePaymentBook late,
      OrderInvoices invoices,
      ShipRequests requests,
      ReplacementShipRequests replacements,
      ShippingApi shipping,
      CollectedCash collected,
      CashPaybackBook paybacks,
      SentBackLines sentBack,
      ReturnedLines returned,
      ReturnWindows returns,
      Consignments consignments,
      TrackingCorrections corrections,
      Clock clock) {
    this.orders = orders;
    this.payments = payments;
    this.money = money;
    this.late = late;
    this.invoices = invoices;
    this.requests = requests;
    this.replacements = replacements;
    this.shipping = shipping;
    this.collected = collected;
    this.paybacks = paybacks;
    this.sentBack = sentBack;
    this.returned = returned;
    this.returns = returns;
    this.consignments = consignments;
    this.corrections = corrections;
    this.clock = clock;
  }

  /**
   * One page of the orders that match, with one query.
   *
   * @param page counts from 1. A page behind the last one has no items
   * @param size how many orders a page holds
   */
  public AdminListedOrder.Page find(Filter filter, Sort sort, int page, int size) {
    if (page < 1 || size < 1) {
      throw new IllegalArgumentException("page and size count from 1");
    }
    return orders.listed(filter, sort == Sort.NEWEST, size, (long) (page - 1) * size);
  }

  /**
   * The numbers of the dashboard (#163), with one query: what waits to be packed, and the orders placed today and in
   * the last seven days. Today is the day in India by the shop's clock, and each period has exactly the moments of the
   * list's {@code from} and {@code to}, so that every number is that of a list.
   */
  public AdminOrderSummary summary() {
    LocalDate today = LocalDate.ofInstant(clock.instant(), OrderNumber.INDIA);
    return orders.summary(Filter.placed(today, today), Filter.placed(today.minusDays(SEVEN_DAYS - 1), today));
  }

  /**
   * One order, of any shopper, with three queries, and its attempts to pay and their refunds, for which payment is
   * asked. invoice is asked for the number of its invoice. For an order that an admin may cancel, also what the cancel
   * would give back, as its listener works it out (#153): one more query, and payment is asked what it took. Then
   * whether its shipping began, with one more query, and once it began its parcel, for which shipping is asked (#149).
   * For an order in cash at its shopper, also the record of its cash, with one more query (#150). For a shipped order,
   * what recording its parcel as come back would give back, as its listener works it out (#152): payment is asked what
   * it took, as for a cancel, which is never allowed with it. For an order that came back, what came back of each line,
   * with one more query, and for one that came back or was returned, its credit note, for which invoice is asked.
   * For an order at its shopper, its return window, with one more query, and while it waits for a return, the
   * request, with one more (#151). While an admin may accept its return, what that would give back, for which payment
   * is asked for an order paid online, and once its return was accepted, with a refund or with a replacement (#403),
   * what came back of each line, with one more query (#401). For an order in cash whose cash was paid back, its payback, with one more query (#402).
   * For an order whose replacement is due or left, the request of its shipping, with one more query, and once that
   * began, its challan, for which invoice is asked (#435). While an admin may ship it or its replacement, what that
   * parcel is worth and the limit of e-way bills, with one more query (#431). While it may be marked delivered, the
   * days that an admin may give as the day of that delivery, by the shop's clock, from its history (#455).
   *
   * @throws ServiceException {@code order_not_found} when no order has this number
   */
  public AdminOrder one(String number) {
    AdminOrder read =
        orders.one(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    OrderId id = read.order().id();
    List<OrderId> order = List.of(id);
    ShipRequest request = requests.of(id).orElse(null);
    // A parcel is recorded only after its request, so shipping is asked only once shipping began.
    List<Shipment> parcels = request == null ? List.of() : shipping.shipmentsOf(order);
    ShownOrder shown = read.order();
    // Cash is recorded only for an order paid in cash at its shopper, so only then is it asked for (#150). A replaced
    // order in cash has its cash recorded always (orders_cash_collected_when_replacing).
    boolean cashMayBeThere =
        shown.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY
            && (CashCollection.AT_ITS_SHOPPER.contains(shown.status()) || REPLACING.contains(shown.status()));
    // A returned order in cash is paid back exactly when its payment is REFUNDED (#402), so only then is it asked for.
    boolean paidBack =
        shown.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY && shown.paymentStatus() == PaymentStatus.REFUNDED;
    AdminOrder found =
        read.shipping(request, Parcels.saleOf(parcels))
            .collected(cashMayBeThere ? collected.of(id).orElse(null) : null)
            .paidBack(paidBack ? paybacks.of(id).orElse(null) : null)
            .returning(returns.stateOf(shown))
            .shippingReplacement(replacingOf(shown, parcels))
            // A tracking number is corrected only once its parcel left (#453), so only then are they asked for.
            .corrected(parcels.isEmpty() ? List.of() : corrections.of(id));
    List<OrderStatus> moves = found.allowedMoves();
    boolean inCash = shown.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY;
    boolean returnable = moves.contains(OrderStatus.RETURNED);
    // An admin may cancel an order, record it as come back or accept its return, never two of them, so payment is
    // asked once at most. The cash of a return is the order's own total, and payment holds none of it.
    Money back =
        moves.contains(OrderStatus.CANCELLED) || moves.contains(OrderStatus.RTO) || (returnable && !inCash)
            ? CancelledOrders.sumOf(CancelledOrders.toGiveBack(money.taken(id), late.paidTwice(id)))
            : null;
    // Only an order that came back or was returned has a credit note (#157), so only then is invoice asked for it.
    boolean cameBack = shown.status() == OrderStatus.RTO;
    String creditNote =
        cameBack || shown.status() == OrderStatus.RETURNED ? invoices.creditNoteFor(id) : null;
    return found
        .with(
            payments.paymentsOf(order),
            payments.refundsOf(order),
            moves.contains(OrderStatus.CANCELLED) ? back : null,
            invoices.numberFor(id))
        .cameBack(
            moves.contains(OrderStatus.RTO) ? back : null,
            cameBack ? sentBack.of(id) : List.of(),
            creditNote)
        .accepting(
            returnable ? (inCash ? shown.total() : back) : null,
            acceptedReturn(shown.status()) ? returned.of(id) : List.of())
        .consigning(consignmentOf(id, moves))
        .deliverable(clock.instant());
  }

  /** The parcel that an admin may ship now, if any (#431): an order is never packed and due a replacement at once. */
  private @Nullable Consignment consignmentOf(OrderId id, List<OrderStatus> moves) {
    if (moves.contains(OrderStatus.SHIPPED)) {
      return consignments.ofSale(id);
    }
    if (moves.contains(OrderStatus.REPLACEMENT_SHIPPED)) {
      return consignments.ofReplacement(id);
    }
    return null;
  }

  /** An order whose return was accepted, with a refund (#401) or with a replacement (#403). */
  private static boolean acceptedReturn(OrderStatus status) {
    return status == OrderStatus.RETURNED || REPLACING.contains(status);
  }

  /** The statuses of an order whose return was accepted with a replacement (#403, #435). */
  static final Set<OrderStatus> REPLACING =
      Set.of(OrderStatus.REPLACEMENT_DUE, OrderStatus.REPLACEMENT_SHIPPED, OrderStatus.REPLACED);

  /**
   * The shipping of the replacement, once it began (#435), with one more query, and its challan, for which invoice is
   * asked once it left. The parcels were read already.
   */
  private AdminOrder.@Nullable Replacing replacingOf(ShownOrder shown, List<Shipment> parcels) {
    if (!REPLACING.contains(shown.status())) {
      return null;
    }
    ReplacementShipRequest request = replacements.of(shown.id()).orElse(null);
    if (request == null) {
      return null;
    }
    Shipment parcel = Parcels.replacementOf(parcels);
    // The challan is issued before the parcel is recorded, so an order with no parcel of its replacement may have one.
    return new AdminOrder.Replacing(request.request(), parcel, invoices.challanFor(shown.id()));
  }
}
