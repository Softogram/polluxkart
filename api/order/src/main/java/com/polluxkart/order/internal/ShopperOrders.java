package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import org.springframework.stereotype.Service;

/** The orders of one shopper, who sees only their own (#135, and the history of #136). */
@Service
public class ShopperOrders {

  private final OrderBook book;

  ShopperOrders(OrderBook book) {
    this.book = book;
  }

  /**
   * One order of this shopper.
   *
   * @throws ServiceException {@code order_not_found} when no order has this number, and when it is another shopper's,
   *     alike, so that nobody learns that it exists
   */
  public ShownOrder one(UserId shopper, String number) {
    return book.shownTo(shopper, number)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no such order of this shopper"));
  }
}
