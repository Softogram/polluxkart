package com.polluxkart.order.internal;

import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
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
 * An admin records that the courier brought a shipped order back to the shop undelivered (#152, RTO: return to
 * origin), with what they found in the parcel: one move to {@code RTO} from the status that their page showed, through
 * {@link OrderStates#move}, and in the same transaction the units back of each line ({@link SentBackCheck}). What
 * follows it, the parcel marked, the credit note, the units back on sale, the refund of an order paid online and the
 * shopper's email, are listeners of {@code OrderSentBack} ({@link SentBackOrders}), so the move decides. The design:
 * docs/design/low-level/issue-152-returned-to-origin.md.
 */
@Service
public class AdminSentBack {

  private static final Logger LOG = LoggerFactory.getLogger(AdminSentBack.class);

  private final OrderBook book;
  private final SentBackLines lines;
  private final OrderStates states;
  private final TransactionTemplate transaction;

  AdminSentBack(OrderBook book, SentBackLines lines, OrderStates states, PlatformTransactionManager transactions) {
    this.book = book;
    this.lines = lines;
    this.states = states;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Records the order as come back, or answers with the move that this key made before, also after the order moved on.
   *
   * @param from the status that the admin's page showed. It succeeds only while the order is still there
   * @param unitsBack how many units of each line passed the check, one number for each line in the order of the lines
   * @param note why units were written off, for the shop. The shopper never sees it. Needed when any unit is written
   *     off
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code illegal_transition} for a status that is not SHIPPED, before anything is read;
   *     {@code order_not_found} for a number that no order has; {@code units_back_invalid} and {@code
   *     write_off_note_needed} for units back that do not fit the order; {@code order_status_changed} when somebody
   *     moved the order since; {@code move_key_reused} for a key of another move, or of this one with other units or
   *     another note. Nothing changed then
   */
  public Moved record(
      UserId admin, String number, OrderStatus from, List<@Nullable Integer> unitsBack, @Nullable String note, UUID key) {
    if (from != OrderStatus.SHIPPED) {
      throw new ServiceException(OrderErrorCode.ILLEGAL_TRANSITION, "an order comes back only from shipped");
    }
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    SentBackCheck check = SentBackCheck.of(lines.soldOf(order), unitsBack, note);
    Moved moved =
        Objects.requireNonNull(
            transaction.execute(
                status -> {
              Moved made =
                  states.move(new Move(order, from, OrderStatus.RTO, Mover.admin(admin), check.note(), key));
              List<SentBackCheck.Line> found = lines.of(order);
              if (found.isEmpty()) {
                lines.write(order, check);
              } else if (!check.sameUnitsAs(found)) {
                throw new ServiceException(
                    OrderErrorCode.MOVE_KEY_REUSED, "the key recorded other units back of this order");
              }
              return made;
            }));
    LOG.atInfo()
        .addKeyValue("event", "order_sent_back")
        .addKeyValue("orderId", order.value())
        .addKeyValue("writtenOff", check.writesOff())
        .log("an admin recorded that an order came back");
    return moved;
  }
}
