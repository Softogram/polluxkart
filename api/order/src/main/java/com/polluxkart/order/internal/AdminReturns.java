package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Returns, as an admin records them at launch (#151): a shopper of a delivered order asks the shop to return it, within
 * the return window and for one of three reasons, and an admin records that request on the order's page; an admin may
 * decline it with a reason that the shopper reads. Each is one move through {@link OrderStates#move}, from the status
 * that the admin's page showed. A request writes its reason in the move's transaction. What follows each move, the
 * shopper's email, is a listener ({@link ReturnEmails}). Accepting a return is #401. The design:
 * docs/design/low-level/issue-151-returns.md.
 */
@Service
public class AdminReturns {

  private static final Logger LOG = LoggerFactory.getLogger(AdminReturns.class);

  private final OrderBook book;
  private final ReturnRequests requests;
  private final ReturnWindows windows;
  private final OrderStates states;
  private final TransactionTemplate transaction;

  AdminReturns(
      OrderBook book,
      ReturnRequests requests,
      ReturnWindows windows,
      OrderStates states,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.requests = requests;
    this.windows = windows;
    this.states = states;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Records that the shopper asked to return the order, or answers with the move that this key made before, also after
   * the order moved on and after the window ended.
   *
   * @param from the status that the admin's page showed. It succeeds only while the order is still there
   * @param reason why the shopper asked
   * @param note what the shopper said, for the shop. The shopper never sees it. Null for none
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not DELIVERED, before anything is read;
   *     {@code order_not_found} for a number that no order has; {@code return_window_over} after the window, for a new
   *     key; {@code order_status_changed} when somebody moved the order since; {@code move_key_reused} for a key of
   *     another move, or of this one with another reason or another note. Nothing changed then
   */
  public Moved ask(
      UserId admin, String number, OrderStatus from, ReturnReason reason, @Nullable String note, UUID key) {
    if (from != OrderStatus.DELIVERED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "a return is asked for only of a delivered order");
    }
    Objects.requireNonNull(reason, "reason");
    OrderId order = orderOf(number);
    // A repeat of the key gets the first answer, also once the window is over: the window is about a new request.
    if (!requests.keyUsed(order, key)) {
      Instant now = windows.now();
      ReturnWindow window =
          windows
              .of(order)
              .orElseThrow(
                  () ->
                      new ServiceException(
                          OrderErrorCode.ORDER_STATUS_CHANGED, "the order was never delivered, as the page saw"));
      if (!window.isOpenAt(now)) {
        throw new ServiceException(
            OrderErrorCode.RETURN_WINDOW_OVER, "the return window closed at " + window.closesAt());
      }
    }
    Moved moved =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
                  Moved made =
                      states.move(
                          new Move(order, from, OrderStatus.RETURN_REQUESTED, Mover.admin(admin), note, key));
                  Optional<ReturnReason> given = requests.reasonOf(made.id());
                  if (given.isEmpty()) {
                    requests.write(made.id(), order, reason);
                  } else if (given.get() != reason) {
                    throw new ServiceException(
                        OrderErrorCode.MOVE_KEY_REUSED, "the key asked for this return with another reason");
                  }
                  return made;
                }));
    LOG.atInfo()
        .addKeyValue("event", "order_return_requested")
        .addKeyValue("orderId", order.value())
        .addKeyValue("reason", reason.name())
        .log("an admin recorded that a shopper asked to return an order");
    return moved;
  }

  /**
   * Declines the return that the order waits for: it is delivered again, and its shopper reads the reason in an email.
   * Nothing else changes. A repeat of the key gets the first answer.
   *
   * @param from the status that the admin's page showed
   * @param reason what the admin writes for the shopper, the note of the move
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not RETURN_REQUESTED, before anything is
   *     read; {@code move_note_needed} without a reason; {@code order_not_found}, {@code order_status_changed} and
   *     {@code move_key_reused} as for every move. Nothing changed then
   */
  public Moved decline(UserId admin, String number, OrderStatus from, @Nullable String reason, UUID key) {
    if (from != OrderStatus.RETURN_REQUESTED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "only a return asked for can be declined");
    }
    OrderId order = orderOf(number);
    Moved moved = states.move(new Move(order, from, OrderStatus.DELIVERED, Mover.admin(admin), reason, key));
    LOG.atInfo()
        .addKeyValue("event", "order_return_declined")
        .addKeyValue("orderId", order.value())
        .log("an admin declined the return of an order");
    return moved;
  }

  private OrderId orderOf(String number) {
    return book.idOf(number)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
  }
}
