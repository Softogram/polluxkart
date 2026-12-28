package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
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
 * decline it with a reason that the shopper reads, or accept it once the item is back and checked (#401). Each is one
 * move through {@link OrderStates#move}, from the status that the admin's page showed. A request writes its reason in
 * the move's transaction, and an accept what passed the check of each line and the cash that is owed. What follows
 * each move is a listener: the shopper's emails ({@link ReturnEmails}), and the credit note, the units back on sale,
 * the refund and the email of an accept ({@link ReturnedOrders}). The designs:
 * docs/design/low-level/issue-151-returns.md and docs/design/low-level/issue-401-accept-returns.md.
 */
@Service
public class AdminReturns {

  private static final Logger LOG = LoggerFactory.getLogger(AdminReturns.class);

  private final OrderBook book;
  private final ReturnRequests requests;
  private final ReturnedLines returned;
  private final ReturnWindows windows;
  private final OrderStates states;
  private final TransactionTemplate transaction;

  AdminReturns(
      OrderBook book,
      ReturnRequests requests,
      ReturnedLines returned,
      ReturnWindows windows,
      OrderStates states,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.requests = requests;
    this.returned = returned;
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

  /**
   * Accepts the return that the order waits for, once the item is back and checked (#401), or answers with the move that
   * this key made before, also after the order moved on. In one transaction with the move: what passed the check of
   * each line, and for an order paid in cash, its cash owed back. The credit note, the units back on sale, the refund
   * and the email follow it.
   *
   * @param from the status that the admin's page showed. It succeeds only while the order is still there
   * @param unitsBack how many units of each line passed the check, one number for each line in the order of the lines
   * @param note why units were written off, for the shop. The shopper never sees it. Needed when any unit is written
   *     off
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not RETURN_REQUESTED, before anything is
   *     read; {@code order_not_found} for a number that no order has; {@code units_back_invalid} and {@code
   *     write_off_note_needed} for units back that do not fit the order; {@code order_status_changed} when somebody
   *     moved the order since; {@code move_key_reused} for a key of another move, or of this one with other units or
   *     another note; {@code cash_not_recorded} for an order in cash whose cash nobody recorded. Nothing changed then
   */
  public Moved accept(
      UserId admin, String number, OrderStatus from, List<@Nullable Integer> unitsBack, @Nullable String note, UUID key) {
    if (from != OrderStatus.RETURN_REQUESTED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "only a return asked for can be accepted");
    }
    OrderId order = orderOf(number);
    UnitsCheck check = UnitsCheck.of(book.soldOf(order), unitsBack, note);
    Moved moved =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
                  Moved made =
                      states.move(new Move(order, from, OrderStatus.RETURNED, Mover.admin(admin), check.note(), key));
                  List<UnitsCheck.Line> found = returned.of(order);
                  if (!found.isEmpty()) {
                    if (!check.sameUnitsAs(found)) {
                      throw new ServiceException(
                          OrderErrorCode.MOVE_KEY_REUSED, "the key recorded other units back of this order");
                    }
                    return made;
                  }
                  returned.write(order, check);
                  owe(order);
                  return made;
                }));
    LOG.atInfo()
        .addKeyValue("event", "order_returned")
        .addKeyValue("orderId", order.value())
        .addKeyValue("writtenOff", check.writesOff())
        .log("an admin accepted the return of an order");
    return moved;
  }

  /**
   * Whether the shop may accept a return of an order paid so (#401): one paid online always, and one paid in cash once
   * an admin recorded that the courier paid its cash, because the shop owes back only cash that it holds. The admin's
   * answer offers the move from this alone.
   */
  public static boolean mayAccept(PaymentMethod method, PaymentStatus payment) {
    return method != PaymentMethod.CASH_ON_DELIVERY || payment == PaymentStatus.COD_COLLECTED;
  }

  /**
   * Under the lock of the move: an order in cash owes its collected cash back from now on, and one whose cash nobody
   * recorded is refused, which undoes the move with everything else of the transaction.
   */
  private void owe(OrderId order) {
    OrderBook.Paid paid =
        book.paymentOf(order).orElseThrow(() -> new IllegalStateException("no order " + order.value()));
    if (!mayAccept(paid.method(), paid.status())) {
      throw new ServiceException(
          OrderErrorCode.CASH_NOT_RECORDED, "the cash of the order is not recorded, so the shop holds none to owe");
    }
    if (paid.method() == PaymentMethod.CASH_ON_DELIVERY) {
      book.markCashOwed(order);
    }
  }

  private OrderId orderOf(String number) {
    return book.idOf(number)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
  }
}
