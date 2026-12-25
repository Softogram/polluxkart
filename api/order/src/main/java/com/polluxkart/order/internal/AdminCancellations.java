package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * An admin cancels an order that is not shipped yet (#153): one move to {@code CANCELLED} from the status that their
 * page showed, with why and a note, through {@link OrderStates#move}. What follows the move (the stock, the refunds and
 * the email) is done by {@link CancelledOrders}, after the move is saved, as for a shopper's cancel. The design:
 * docs/design/low-level/issue-153-admin-cancels-with-refund.md.
 */
@Service
public class AdminCancellations {

  private static final Logger LOG = LoggerFactory.getLogger(AdminCancellations.class);

  private final OrderBook book;
  private final OrderStates states;

  AdminCancellations(OrderBook book, OrderStates states) {
    this.book = book;
    this.states = states;
  }

  /**
   * Cancels the order, or answers with the cancel that this key made before, also after the order moved on.
   *
   * @param from the status that the admin's page showed. The cancel succeeds only while the order is still there
   * @param note the admin's own words, for the shop. The shopper never sees them
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that an admin may not cancel from, before
   *     anything is read; {@code order_not_found} for a number that no order has; {@code move_note_needed} without a
   *     note; {@code order_status_changed} when somebody moved the order since; {@code move_key_reused} for a key of
   *     another move. Nothing changed then
   */
  public Moved cancel(UserId admin, String number, OrderStatus from, CancelReason reason, String note, UUID key) {
    if (!mayCancelFrom(from)) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin does not cancel from " + from);
    }
    var order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    Moved moved =
        states.move(new Move(order, from, OrderStatus.CANCELLED, Mover.admin(admin), note, reason, key));
    LOG.atInfo()
        .addKeyValue("event", "order_cancelled_by_admin")
        .addKeyValue("orderId", order.value())
        .addKeyValue("from", from.name())
        .addKeyValue("reason", reason.name())
        .log("an admin cancelled an order");
    return moved;
  }

  /** Whether the table lets an admin cancel an order from this status: confirmed or packed, never once shipped. */
  public static boolean mayCancelFrom(OrderStatus from) {
    return Transitions.allowed(from, OrderStatus.CANCELLED, Mover.Kind.ADMIN).isPresent();
  }
}
