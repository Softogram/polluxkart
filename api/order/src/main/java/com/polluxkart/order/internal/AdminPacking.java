package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * An admin packs a confirmed order (#149): one move to {@code PACKED} from the status that their page showed, through
 * {@link OrderStates#move}. Nothing else changes: the units stay held, and the money is untouched. From then on the
 * shopper can no longer cancel it themselves (#137), and an admin still can (#153). The design:
 * docs/design/low-level/issue-149-pack-and-ship.md.
 */
@Service
public class AdminPacking {

  private static final Logger LOG = LoggerFactory.getLogger(AdminPacking.class);

  private final OrderBook book;
  private final OrderStates states;

  AdminPacking(OrderBook book, OrderStates states) {
    this.book = book;
    this.states = states;
  }

  /**
   * Packs the order, or answers with the move that this key made before, also after the order moved on.
   *
   * @param from the status that the admin's page showed. Packing succeeds only while the order is still there
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not CONFIRMED, before anything is read;
   *     {@code order_not_found} for a number that no order has; {@code order_status_changed} when somebody moved the
   *     order since; {@code move_key_reused} for a key of another move. Nothing changed then
   */
  public Moved pack(UserId admin, String number, OrderStatus from, UUID key) {
    if (Transitions.allowed(from, OrderStatus.PACKED, Mover.Kind.ADMIN).isEmpty()) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin does not pack from " + from);
    }
    var order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    Moved moved = states.move(new Move(order, from, OrderStatus.PACKED, Mover.admin(admin), null, key));
    LOG.atInfo()
        .addKeyValue("event", "order_packed")
        .addKeyValue("orderId", order.value())
        .log("an admin packed an order");
    return moved;
  }
}
