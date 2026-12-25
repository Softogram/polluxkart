package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Confirms an order once its money is taken (#139): keeps its stock past the hold, then moves it on. The request that
 * checked the payment calls it, so that the shopper sees the paid order at once, and the event of the payment calls it
 * again, so that a crash between the two loses nothing. A repeat changes nothing.
 *
 * <p>A payment that cannot confirm its order is settled by the event's listener alone, through {@link LatePayments}
 * (#144), so that each payment is settled once: the request and the expiry job leave it to the listener.
 */
@Component
class PaidOrders {

  private static final Logger LOG = LoggerFactory.getLogger(PaidOrders.class);

  private final OrderBook book;
  private final OrderStates states;
  private final InventoryApi inventory;
  private final LatePayments late;
  private final TransactionTemplate transaction;

  PaidOrders(
      OrderBook book,
      OrderStates states,
      InventoryApi inventory,
      LatePayments late,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.states = states;
    this.inventory = inventory;
    this.late = late;
    this.transaction = new TransactionTemplate(transactions);
  }

  /** Confirms the order, or settles a payment that came too late for it, or twice. */
  @ApplicationModuleListener(id = "order.confirm_paid_order", propagation = Propagation.NOT_SUPPORTED)
  void on(PaymentCaptured captured) {
    if (!confirm(captured)) {
      late.settle(captured);
    }
  }

  /**
   * Confirms the order that this money pays, or finds that it is confirmed by it already. Call it with no transaction
   * open, because it asks inventory.
   *
   * @return false, and nothing of the order changed, when the order cannot be confirmed: it was cancelled, another
   *     payment paid it, or its stock went back on the shelf. The event's listener then settles the payment (#144)
   */
  boolean confirm(PaymentCaptured captured) {
    OrderId id = captured.order();
    PayableOrder order =
        book.payable(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its payment"));
    if (!order.total().equals(captured.amount())) {
      return notConfirmed(captured, order.status(), "its total is another amount");
    }
    // The stock first: an order is never confirmed for units that are back on the shelf.
    if (order.status() == OrderStatus.PENDING_PAYMENT
        && inventory.commit(order.reservation()).outcome() == MoveOutcome.NOT_ALLOWED) {
      return notConfirmed(captured, order.status(), "its stock was given back");
    }
    boolean confirmed = Boolean.TRUE.equals(transaction.execute(open -> {
      book.markCaptured(id);
      try {
        // The attempt's id is the key: whoever comes second with it gets the first one's move again.
        states.move(
            new Move(
                id, OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.shop(), null, captured.payment()));
        return true;
      } catch (ServiceException refused) {
        if (refused.errorCode() != OrderErrorCode.ORDER_STATUS_CHANGED) {
          throw refused;
        }
        open.setRollbackOnly();
        return false;
      }
    }));
    return confirmed || notConfirmed(captured, order.status(), "it does not wait for a payment");
  }

  private static boolean notConfirmed(PaymentCaptured captured, OrderStatus status, String why) {
    // Settled by the event's listener (#144), so no person needs to act on it.
    LOG.atInfo()
        .addKeyValue("event", "captured_payment_without_order")
        .addKeyValue("orderId", captured.order().value())
        .addKeyValue("orderStatus", status.name())
        .addKeyValue("paymentId", captured.payment())
        .addKeyValue("why", why)
        .log("money was taken for an order that cannot be confirmed");
    return false;
  }
}
