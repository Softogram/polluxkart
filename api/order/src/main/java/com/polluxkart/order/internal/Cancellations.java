package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A shopper cancels their own order before it is packed (#137): one move to {@code CANCELLED} from the status that
 * their page showed, through {@link OrderStates#move}. What follows the move (the stock, the refunds and the email) is
 * done by {@link CancelledOrders}, after the move is saved. The design:
 * docs/design/low-level/issue-137-shopper-cancels-before-packing.md.
 */
@Service
public class Cancellations {

  private static final Logger LOG = LoggerFactory.getLogger(Cancellations.class);

  private final ShopperOrders orders;
  private final OrderPayments payments;
  private final OrderBook book;
  private final OrderStates states;
  private final TransactionTemplate transaction;

  Cancellations(
      ShopperOrders orders,
      OrderPayments payments,
      OrderBook book,
      OrderStates states,
      PlatformTransactionManager transactions) {
    this.orders = orders;
    this.payments = payments;
    this.book = book;
    this.states = states;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Cancels the shopper's own order, or answers with the cancel that this key made before, also after the order moved
   * on. Opens no transaction before it has asked payment, which no open transaction may do.
   *
   * @param from the status that the shopper's page showed. The cancel succeeds only while the order is still there
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that a shopper may not cancel from, before
   *     anything is read; {@code order_not_found} for another shopper's order, as for one that does not exist; {@code
   *     payment_being_checked} while a payment of the waiting order is with Razorpay; {@code order_status_changed} when
   *     somebody moved the order since; {@code move_key_reused} for a key of another move. Nothing changed then
   */
  public Moved cancel(UserId shopper, String number, OrderStatus from, UUID key) {
    if (!shopperMayCancelFrom(from)) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "a shopper does not cancel from " + from);
    }
    ShownOrder order = orders.one(shopper, number);
    if (from == OrderStatus.PENDING_PAYMENT && payments.canPay(order).payNow() == PayNow.BEING_CHECKED) {
      throw new ServiceException(
          OrderErrorCode.PAYMENT_BEING_CHECKED, "a payment of the order is with Razorpay, and is checked first");
    }
    Moved moved =
        Objects.requireNonNull(
            transaction.execute(
                open -> {
                  if (from == OrderStatus.PENDING_PAYMENT) {
                    // Holds the order's row until the move is written. Nothing changes for a repeat, which finds the
                    // order cancelled already, and a refusal of the move below rolls this back.
                    book.markFailed(order.id());
                  }
                  return states.move(
                      new Move(order.id(), from, OrderStatus.CANCELLED, Mover.shopper(shopper), null, key));
                }));
    LOG.atInfo()
        .addKeyValue("event", "order_cancelled_by_shopper")
        .addKeyValue("orderId", order.id().value())
        .addKeyValue("from", from.name())
        .log("a shopper cancelled their order");
    return moved;
  }

  /**
   * Whether the shopper may cancel the order now, which the order's page shows as a button: the table lets them from
   * its status, and no payment of it is being checked.
   */
  public static boolean mayCancel(OrderStatus status, PayNow payNow) {
    return shopperMayCancelFrom(status) && payNow != PayNow.BEING_CHECKED;
  }

  private static boolean shopperMayCancelFrom(OrderStatus from) {
    return Transitions.allowed(from, OrderStatus.CANCELLED, Mover.Kind.SHOPPER).isPresent();
  }
}
