package com.polluxkart.order.internal;

import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.springframework.stereotype.Service;

/** A shopper's orders for the copy of their own data (#166). */
@Service
class OrderData implements OrderDataApi {

  private final OrderBook book;

  OrderData(OrderBook book) {
    this.book = book;
  }

  @Override
  public List<SavedOrder> ordersOf(UserId account) {
    return book.ofShopper(account.value());
  }
}
