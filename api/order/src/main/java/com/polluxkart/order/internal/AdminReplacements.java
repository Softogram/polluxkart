package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.Replacements;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A return accepted with a replacement of the same item at no charge, in place of a refund (#403). An admin who has
 * the item back and checked it records what passed the check of each line, as for a refund (#401), and the shop holds
 * every unit of the order once more for the replacement, before the move, so that the admin learns at the press when
 * there is none to send. No money moves, and no paper is issued: the first invoice stays, and the replacement travels
 * with a delivery challan when it ships (#434, #435). What follows the move is {@link ReplacementsDue}. The design:
 * docs/design/low-level/issue-403-replacement.md.
 */
@Service
public class AdminReplacements {

  private static final Logger LOG = LoggerFactory.getLogger(AdminReplacements.class);

  /**
   * How long the replacement's units are held before the listener commits them. The sweeper gives them back only 15
   * minutes after that (#124), so a listener that is tried again for most of an hour still finds them.
   */
  static final int HOLD_MINUTES = 30;

  private final OrderBook book;
  private final ReturnRequests requests;
  private final ReturnedLines returned;
  private final Replacements replacements;
  private final OrderStates states;
  private final InventoryApi inventory;
  private final TransactionTemplate transaction;

  AdminReplacements(
      OrderBook book,
      ReturnRequests requests,
      ReturnedLines returned,
      Replacements replacements,
      OrderStates states,
      InventoryApi inventory,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.requests = requests;
    this.returned = returned;
    this.replacements = replacements;
    this.states = states;
    this.inventory = inventory;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Accepts the return that the order waits for with a replacement, or answers with the move that this key made before,
   * also after the order moved on. Before the move, the units of every line are held in stock for the replacement. In
   * one transaction with the move: what passed the check of each line, and the replacement with its reservation. An
   * order in cash is replaced only once its cash is recorded, as it is refunded only then (#401).
   *
   * @param from the status that the admin's page showed. It succeeds only while the order is still there
   * @param unitsBack how many units of each line passed the check, one number for each line in the order of the lines
   * @param note why units were written off, for the shop. The shopper never sees it. Needed when any unit is written
   *     off
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not RETURN_REQUESTED, before anything is
   *     read; {@code order_not_found} for a number that no order has; {@code units_back_invalid} and {@code
   *     write_off_note_needed} for units back that do not fit the order; {@code replacement_out_of_stock} when too few
   *     units of a line are free; {@code replacement_in_progress} while another press holds the units of this order's
   *     replacement; {@code order_status_changed} when somebody moved the order since, or when an earlier press with
   *     this key was refused; {@code move_key_reused} for a key of another move, or of this one with other units or
   *     another note; {@code cash_not_recorded} for an order in cash whose cash nobody recorded. Nothing changed then,
   *     and nothing stays held
   */
  public Moved replace(
      UserId admin, String number, OrderStatus from, List<@Nullable Integer> unitsBack, @Nullable String note, UUID key) {
    if (from != OrderStatus.RETURN_REQUESTED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "only a return asked for can be replaced");
    }
    OrderId order = orderOf(number);
    UnitsCheck check = UnitsCheck.of(book.soldOf(order), unitsBack, note);
    Move move = new Move(order, from, OrderStatus.REPLACEMENT_DUE, Mover.admin(admin), check.note(), key);
    // A repeat of a key that moved the order holds nothing: it gets the first answer, or move_key_reused.
    ReservationId held = requests.keyUsed(order, key) ? null : hold(order, from, key);
    Moved moved;
    try {
      moved = Objects.requireNonNull(transaction.execute(status -> moveAndRecord(move, check, held)));
    } catch (RuntimeException refused) {
      giveBack(order, held, refused);
      throw refused;
    }
    LOG.atInfo()
        .addKeyValue("event", "order_replacement_due")
        .addKeyValue("orderId", order.value())
        .addKeyValue("writtenOff", check.writesOff())
        .log("an admin accepted the return of an order with a replacement");
    return moved;
  }

  /**
   * The key of the replacement's units in inventory, the same for one order and one press of an admin: a press sent
   * twice holds them once, and two presses at once with one key share them.
   */
  static UUID stockKeyOf(OrderId order, UUID key) {
    return UUID.nameUUIDFromBytes(
        ("order.replacement_stock/" + order.value() + "/" + key).getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Every unit of every line, as it was sold, held for the replacement. Inventory decides who gets the last unit, under
   * its own lock, and lets an order hold stock with one reservation at a time.
   */
  private ReservationId hold(OrderId order, OrderStatus from, UUID key) {
    List<ReserveStock.Line> lines =
        book.unitsOf(order).stream().map(units -> new ReserveStock.Line(units.sku(), units.quantity())).toList();
    Reservation reserved;
    try {
      reserved = inventory.reserve(new ReserveStock(stockKeyOf(order, key), order, lines, HOLD_MINUTES));
    } catch (ServiceException refused) {
      if (!"order_holds_stock".equals(refused.errorCode().code())) {
        throw refused;
      }
      // Another press holds the units of a replacement: it is still at work, or it won and the order moved on.
      boolean movedOn = book.payable(order).map(now -> now.status() != from).orElse(true);
      throw movedOn
          ? new ServiceException(OrderErrorCode.ORDER_STATUS_CHANGED, "the order was replaced by another press")
          : new ServiceException(
              OrderErrorCode.REPLACEMENT_IN_PROGRESS, "another press holds the units of this order's replacement");
    }
    if (reserved.outcome() == ReservationOutcome.OUT_OF_STOCK) {
      throw new ServiceException(
          OrderErrorCode.REPLACEMENT_OUT_OF_STOCK, "too few units are free to send a replacement of this order");
    }
    if (reserved.outcome() == ReservationOutcome.RELEASED) {
      // An earlier press with this key was refused, and gave its units back: that press is over.
      throw new ServiceException(
          OrderErrorCode.ORDER_STATUS_CHANGED, "an earlier press with this key was refused, so look at the order again");
    }
    return Objects.requireNonNull(reserved.id(), "a reservation that holds stock has an id");
  }

  /** Under the lock of the move: what passed the check, the cash, and the replacement, or the first press's answer. */
  private Moved moveAndRecord(Move move, UnitsCheck check, @Nullable ReservationId held) {
    OrderId order = move.order();
    Moved made = states.move(move);
    List<UnitsCheck.Line> found = returned.of(order);
    if (!found.isEmpty()) {
      if (!check.sameUnitsAs(found)) {
        throw new ServiceException(OrderErrorCode.MOVE_KEY_REUSED, "the key recorded other units back of this order");
      }
      return made;
    }
    if (held == null) {
      throw new IllegalStateException("order " + order.value() + " moved with a key that held no stock");
    }
    returned.write(order, check);
    OrderBook.Paid paid =
        book.paymentOf(order).orElseThrow(() -> new IllegalStateException("no order " + order.value()));
    if (!AdminReturns.mayAccept(paid.method(), paid.status())) {
      throw new ServiceException(
          OrderErrorCode.CASH_NOT_RECORDED, "the cash of the order is not recorded, so the shop sends no second unit");
    }
    replacements.write(order, made.id(), held);
    return made;
  }

  /**
   * After a refusal, the units that this press held go back, unless they are the replacement's: a second press with the
   * same key, whose first press won, holds the same reservation, and must keep it. If inventory cannot give them back
   * now, the sweeper does after the hold (#124).
   */
  private void giveBack(OrderId order, @Nullable ReservationId held, RuntimeException refused) {
    if (held == null) {
      return;
    }
    boolean theReplacements =
        replacements.of(order).map(replacement -> replacement.reservation().equals(held)).orElse(false);
    if (theReplacements) {
      return;
    }
    try {
      inventory.release(held);
    } catch (RuntimeException failed) {
      refused.addSuppressed(failed);
      LOG.atWarn()
          .addKeyValue("event", "replacement_stock_not_given_back")
          .addKeyValue("orderId", order.value())
          .addKeyValue("reservationId", held.value())
          .log("the units of a refused replacement go back when their hold ends");
    }
  }

  private OrderId orderOf(String number) {
    return book.idOf(number)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
  }
}
