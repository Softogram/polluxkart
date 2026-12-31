package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * The numbers of the orders that the people who run the shop need for a normal day (#163), all from one reading of
 * the database. Each one is exactly the count, or the sum of the totals, of a list that the admin list of orders
 * (#147) gives with its own filters, so that an admin who opens the list finds the same orders.
 *
 * @param toPack what waits to be packed now, whenever it was placed
 * @param packed what is packed and waits for the courier now (#424)
 * @param cashToCome the delivered orders in cash whose cash has not come from the courier yet (#424)
 * @param today the orders placed today, in India
 * @param sevenDays the orders placed today and in the six days before it, in India
 */
public record AdminOrderSummary(ToPack toPack, Packed packed, CashToCome cashToCome, Placed today, Placed sevenDays) {

  public AdminOrderSummary {
    Objects.requireNonNull(toPack, "toPack");
    Objects.requireNonNull(packed, "packed");
    Objects.requireNonNull(cashToCome, "cashToCome");
    Objects.requireNonNull(today, "today");
    Objects.requireNonNull(sevenDays, "sevenDays");
  }

  /**
   * The confirmed orders: paid online, or to be paid in cash at the door. The list {@code ?status=CONFIRMED}.
   *
   * @param orders how many there are
   * @param inCash how many of them are paid in cash at the door: the list with {@code paymentStatus=COD_PENDING} too
   * @param cashToCollect what the couriers collect at the door for those, GST included
   */
  public record ToPack(long orders, long inCash, Money cashToCollect) {

    public ToPack {
      Objects.requireNonNull(cashToCollect, "cashToCollect");
      if (orders < 0 || inCash < 0 || inCash > orders) {
        throw new IllegalArgumentException("orders to pack " + orders + ", in cash " + inCash);
      }
    }
  }

  /**
   * The packed orders, whenever they were placed, which wait for the courier: the list {@code ?status=PACKED}.
   *
   * @param orders how many there are
   */
  public record Packed(long orders) {

    public Packed {
      if (orders < 0) {
        throw new IllegalArgumentException("packed orders " + orders);
      }
    }
  }

  /**
   * The delivered orders whose shoppers paid the courier in cash at the door, and whose cash no admin has recorded
   * yet (#150): the list {@code ?status=DELIVERED&paymentStatus=COD_PENDING}.
   *
   * @param orders how many there are
   * @param total what the couriers collected for them, GST included
   */
  public record CashToCome(long orders, Money total) {

    public CashToCome {
      Objects.requireNonNull(total, "total");
      if (orders < 0) {
        throw new IllegalArgumentException("orders whose cash is to come " + orders);
      }
    }
  }

  /**
   * The orders placed between two days, both counted in full: the list {@code ?from=&to=}. Whatever happened to them
   * since, every order counts with the total that its shopper pays, as it was placed.
   *
   * @param orders how many were placed
   * @param total what their shoppers pay together, GST, delivery and the fee for cash included
   * @param byStatus the same orders by where each stands now, in the order of the lifecycle, only the statuses that
   *     some order has. Together they make {@code orders} and {@code total}
   */
  public record Placed(LocalDate from, LocalDate to, long orders, Money total, List<ByStatus> byStatus) {

    public Placed {
      Objects.requireNonNull(from, "from");
      Objects.requireNonNull(to, "to");
      Objects.requireNonNull(total, "total");
      byStatus = List.copyOf(byStatus);
      if (to.isBefore(from)) {
        throw new IllegalArgumentException("the days run from " + from + " to " + to);
      }
    }
  }

  /**
   * The orders of one status in a period: the list {@code ?from=&to=&status=}.
   *
   * @param total what their shoppers pay together, GST included
   */
  public record ByStatus(OrderStatus status, long orders, Money total) {

    public ByStatus {
      Objects.requireNonNull(status, "status");
      Objects.requireNonNull(total, "total");
      if (orders < 1) {
        throw new IllegalArgumentException("a status without orders is left out: " + status);
      }
    }
  }
}
