package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.api.RefundProcessed;
import com.polluxkart.payment.api.RefundRequested;
import com.polluxkart.shared.OrderId;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Follows the refunds of an order's money (#145): {@code REFUND_PENDING} while a refund of an order that was
 * cancelled, sent back or returned is on its way, and {@code REFUNDED} once each refund of it is processed. Payment's
 * two events come in any order, and each can come twice, so each listener writes what it heard and works the status
 * out again from all that was heard, under a hold of the order's row. Neither decides that money goes back: the
 * tickets that cancel and return orders ask payment for refunds.
 */
@Component
class OrderRefunds {

  private final OrderBook book;

  OrderRefunds(OrderBook book) {
    this.book = book;
  }

  @ApplicationModuleListener(id = "order.note_refund_requested")
  void on(RefundRequested requested) {
    book.holdForRefunds(requested.order());
    book.heardRefund(requested.order(), requested.refund(), requested.amount());
    follow(requested.order());
  }

  @ApplicationModuleListener(id = "order.note_refund_processed")
  void on(RefundProcessed processed) {
    book.holdForRefunds(processed.order());
    book.heardRefundProcessed(processed.order(), processed.refund(), processed.amount(), processed.at());
    follow(processed.order());
  }

  /** At most one of the two changes anything. */
  private void follow(OrderId order) {
    book.markRefundPending(order);
    book.markRefunded(order);
  }
}
