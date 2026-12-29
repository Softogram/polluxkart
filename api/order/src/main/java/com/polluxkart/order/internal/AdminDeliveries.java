package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * An admin marks a shipped order delivered, once the courier says that the parcel reached its shopper (#150): one move
 * to {@code DELIVERED} from the status that their page showed, through {@link OrderStates#move}. Its moment is the
 * delivery's. What follows it, the parcel marked delivered and the shopper's email, are listeners of {@code
 * OrderDelivered} ({@link DeliveredOrders}), so the move decides. The design:
 * docs/design/low-level/issue-150-mark-delivered-and-cash-collected.md.
 */
@Service
public class AdminDeliveries {

  private static final Logger LOG = LoggerFactory.getLogger(AdminDeliveries.class);

  private final OrderBook book;
  private final OrderStates states;

  AdminDeliveries(OrderBook book, OrderStates states) {
    this.book = book;
    this.states = states;
  }

  /**
   * Marks the order delivered, or answers with the move that this key made before, also after the order moved on.
   *
   * @param from the status that the admin's page showed. It succeeds only while the order is still there
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not SHIPPED, before anything is read: the
   *     other move to DELIVERED declines a return (#151); {@code order_not_found} for a number that no order has;
   *     {@code order_status_changed} when somebody moved the order since; {@code move_key_reused} for a key of another
   *     move. Nothing changed then
   */
  public Moved deliver(UserId admin, String number, OrderStatus from, UUID key) {
    if (from != OrderStatus.SHIPPED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin marks delivered a shipped order only");
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    Moved moved = states.move(new Move(order, from, OrderStatus.DELIVERED, Mover.admin(admin), null, key));
    LOG.atInfo()
        .addKeyValue("event", "order_delivered")
        .addKeyValue("orderId", order.value())
        .log("an admin marked an order delivered");
    return moved;
  }

  /**
   * Marks the replacement of the order delivered (#435): one move from REPLACEMENT_SHIPPED to REPLACED, whose moment is
   * the delivery's, or the move that this key made before. Its parcel is marked delivered and its shopper gets one
   * email, by listeners of {@code OrderReplaced} ({@link ReplacementsShipped}).
   *
   * @throws ServiceException {@code illegal_transition} for a status that is not REPLACEMENT_SHIPPED, before anything
   *     is read; {@code order_not_found}; {@code order_status_changed} when the order is not there; {@code
   *     move_key_reused} for a key of another move. Nothing changed then
   */
  public Moved deliverReplacement(UserId admin, String number, OrderStatus from, UUID key) {
    if (from != OrderStatus.REPLACEMENT_SHIPPED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an admin marks delivered a shipped replacement only");
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    Moved moved = states.move(new Move(order, from, OrderStatus.REPLACED, Mover.admin(admin), null, key));
    LOG.atInfo()
        .addKeyValue("event", "replacement_delivered")
        .addKeyValue("orderId", order.value())
        .log("an admin marked the replacement of an order delivered");
    return moved;
  }
}
