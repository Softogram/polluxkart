package com.polluxkart.inventory.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.inventory.internal.persistence.LowStockLimits;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where admins keep the stock. They never type a number: they record what arrived and what they corrected,
 * and each of these is a movement in a history that nobody can change.
 */
@Service
public class StockAdmin {

  private final StockBook book;
  private final StockMovements movements;
  private final LowStockLimits limits;
  private final StockLog log;
  private final TransactionTemplate transaction;

  StockAdmin(
      StockBook book,
      StockMovements movements,
      LowStockLimits limits,
      StockLog log,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.movements = movements;
    this.limits = limits;
    this.log = log;
    this.transaction = new TransactionTemplate(transactions);
  }

  /** One for each version, in the order asked, also for one that has never had a movement. */
  public List<Stock> stockOf(List<UUID> skus) {
    var asked = new LinkedHashSet<>(skus);
    Map<UUID, Stock> found =
        book.stockOf(asked).stream()
            .collect(Collectors.toMap(Stock::skuId, Function.identity()));
    return asked.stream().map(sku -> found.getOrDefault(sku, Stock.none(sku))).toList();
  }

  /** New units arrived. */
  public Movement receive(
      UserId admin, UUID sku, UUID idempotencyKey, int quantity, @Nullable String note) {
    if (quantity <= 0) {
      throw new IllegalArgumentException("a receipt adds units");
    }
    return write(
        admin,
        new Movement.Change(
            sku, Reason.RECEIPT, null, quantity, admin.value(), note, idempotencyKey));
  }

  /** The number was wrong, or units were damaged or lost. */
  public Movement adjust(
      UserId admin,
      UUID sku,
      UUID idempotencyKey,
      int change,
      Cause cause,
      @Nullable String note) {
    if (change == 0) {
      throw new IllegalArgumentException("an adjustment changes the number");
    }
    if (cause.onlyTakesAway() && change > 0) {
      throw new ServiceException(InventoryErrorCode.CAUSE_DOES_NOT_FIT, cause + " adds units");
    }
    if (cause == Cause.OTHER && note == null) {
      throw new ServiceException(InventoryErrorCode.NOTE_NEEDED, "other cause without a note");
    }
    return write(
        admin,
        new Movement.Change(
            sku, Reason.ADJUSTMENT, cause, change, admin.value(), note, idempotencyKey));
  }

  /**
   * The newest first.
   *
   * @param before the id of the last movement of the page before, or null for the first page
   */
  public Page history(UUID sku, @Nullable UUID before, int size) {
    // One more than asked for says whether there is another page.
    List<Movement> found = book.history(sku, before, size + 1);
    return found.size() > size
        ? new Page(new ArrayList<>(found.subList(0, size)), false)
        : new Page(found, true);
  }

  public record Page(List<Movement> movements, boolean isLast) {}

  public LowStockLimit lowStockLimit() {
    return limits.read();
  }

  /**
   * Versions run low, or stop running low, at once, and no {@code StockLow} is published for them: that
   * event says that a movement made a version run low.
   *
   * @param version of the limit that the admin saw. Somebody else may have changed it since
   * @param units 0 to {@link LowStockLimit#MOST}. The controller checks it, and the database refuses others
   */
  public void changeLowStockLimit(UserId admin, long version, int units) {
    transaction.executeWithoutResult(
        status -> {
          LowStockLimit before = limits.hold();
          if (before.version() != version) {
            throw new OptimisticLockingFailureException(
                "the form shows version " + version + ", and the newest is " + before.version());
          }
          // A save that changes nothing leaves no trace.
          if (before.units() != units) {
            limits.change(units);
            log.write(
                admin,
                AuditedAction.LOW_STOCK_LIMIT_CHANGED,
                null,
                new Change(
                    AuditedField.LOW_STOCK_LIMIT,
                    String.valueOf(before.units()),
                    String.valueOf(units)));
          }
        });
  }

  /**
   * A form that is sent twice, because the network failed or somebody pressed twice, counts once: the
   * second time gets the movement of the first.
   */
  private Movement write(UserId admin, Movement.Change change) {
    var earlier = book.findByKey(change.idempotencyKey());
    if (earlier.isPresent()) {
      return theSame(earlier.get(), change);
    }
    try {
      return transaction.execute(status -> writeNow(admin, change));
    } catch (DuplicateKeyException sameMoment) {
      // The other one has waited for this one, and is now saved.
      return theSame(book.findByKey(change.idempotencyKey()).orElseThrow(), change);
    } catch (ServiceException refused) {
      // A double press that takes the last units. This one waited for the stock row, and the database
      // refused it as too low before it could see that the first one, now saved, has the same key.
      if (refused.errorCode() == InventoryErrorCode.STOCK_TOO_LOW) {
        var first = book.findByKey(change.idempotencyKey());
        if (first.isPresent()) {
          return theSame(first.get(), change);
        }
      }
      throw refused;
    }
  }

  private Movement writeNow(UserId admin, Movement.Change change) {
    Movement written =
        movements
            .write(change)
            .orElseThrow(
                () ->
                    new ServiceException(
                        InventoryErrorCode.STOCK_TOO_LOW,
                        "stock of " + change.skuId() + " cannot change by " + change.deltaOnHand()));
    var onHand =
        new Change(
            AuditedField.STOCK_ON_HAND,
            String.valueOf(written.onHandAfter() - written.deltaOnHand()),
            String.valueOf(written.onHandAfter()));
    if (written.reason() == Reason.RECEIPT) {
      log.write(admin, AuditedAction.STOCK_RECEIVED, written.skuId(), onHand);
    } else {
      var cause = new Change(AuditedField.STOCK_CAUSE, null, String.valueOf(written.cause()));
      log.write(admin, AuditedAction.STOCK_ADJUSTED, written.skuId(), onHand, cause);
    }
    return written;
  }

  private static Movement theSame(Movement earlier, Movement.Change change) {
    if (!earlier.isThe(change)) {
      throw new ServiceException(
          InventoryErrorCode.IDEMPOTENCY_KEY_REUSED,
          "key " + change.idempotencyKey() + " was used for another change");
    }
    return earlier;
  }
}
