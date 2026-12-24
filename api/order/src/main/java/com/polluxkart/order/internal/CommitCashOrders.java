package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.internal.persistence.OrderBook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * A cash order is confirmed when it is placed, so its stock must stay held past the hold of 30 minutes: this commits
 * its reservation, after the order is saved. It is tried again until it succeeds, and a repeat changes nothing (#123).
 * An online order's reservation waits for its payment (E13).
 */
@Component
class CommitCashOrders {

  private static final Logger LOG = LoggerFactory.getLogger(CommitCashOrders.class);

  private final OrderBook book;
  private final InventoryApi inventory;

  CommitCashOrders(OrderBook book, InventoryApi inventory) {
    this.book = book;
    this.inventory = inventory;
  }

  @ApplicationModuleListener(id = "order.commit_cash_order", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderPlaced placed) {
    book.reservationOfCashOrder(placed.order())
        .ifPresent(
            reservation -> {
              ReservationMove move = inventory.commit(reservation);
              if (move.outcome() == MoveOutcome.NOT_ALLOWED && cancelled(placed)) {
                // The shopper cancelled it before this listener came (#137), and its stock went back: as it should.
                LOG.atInfo()
                    .addKeyValue("event", "cash_order_cancelled_before_commit")
                    .addKeyValue("orderId", placed.order().value())
                    .log("a cash order was cancelled before its stock was committed");
              } else if (move.outcome() == MoveOutcome.NOT_ALLOWED) {
                // Only the sweeper releases an active reservation, after 45 minutes that this listener did not get.
                LOG.atError()
                    .addKeyValue("event", "cash_order_lost_its_stock")
                    .addKeyValue("orderId", placed.order().value())
                    .addKeyValue("reservationId", reservation.value())
                    .addKeyValue("status", move.status())
                    .log("a confirmed cash order holds no stock");
              }
            });
  }

  private boolean cancelled(OrderPlaced placed) {
    return book.payable(placed.order()).map(order -> order.status() == OrderStatus.CANCELLED).orElse(false);
  }
}
