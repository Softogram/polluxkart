package com.polluxkart.order.internal;

import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.api.SavedPayback;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.springframework.stereotype.Service;

/** A shopper's orders, and the cash paid back of them (#402), for the copy of their own data (#166). */
@Service
class OrderData implements OrderDataApi {

  private final OrderBook book;
  private final CashPaybackBook paybacks;

  OrderData(OrderBook book, CashPaybackBook paybacks) {
    this.book = book;
    this.paybacks = paybacks;
  }

  @Override
  public List<SavedOrder> ordersOf(UserId account) {
    return book.ofShopper(account.value());
  }

  @Override
  public List<SavedPayback> paybacksOf(UserId account) {
    return paybacks.ofShopper(account).stream()
        .map(
            numbered -> {
              CashPayback.Sent sent = numbered.payback().sent();
              return new SavedPayback(
                  numbered.number(),
                  sent.amount(),
                  sent.way().name(),
                  sent.upiId(),
                  sent.accountNumber(),
                  sent.ifsc(),
                  sent.reference(),
                  numbered.payback().at());
            })
        .toList();
  }
}
