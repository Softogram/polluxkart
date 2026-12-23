package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrdersForAdmins;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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

  private final OrdersForAdmins orders;
  private final PaymentDataApi payments;

  AdminOrders(OrdersForAdmins orders, PaymentDataApi payments) {
    this.orders = orders;
    this.payments = payments;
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
   * One order, of any shopper, with three queries, and its attempts to pay, for which payment is asked.
   *
   * @throws ServiceException {@code order_not_found} when no order has this number
   */
  public AdminOrder one(String number) {
    AdminOrder found =
        orders.one(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    return found.with(payments.paymentsOf(List.of(found.order().id())));
  }
}
