package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationExpired;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.inventory.internal.persistence.ReservationBook;
import com.polluxkart.inventory.internal.persistence.ReservationBook.Held;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holds stock for orders, and gives it back or lets it leave with them. Every change of a number is a
 * movement through {@link StockMovements}, in the same transaction as the reservation it belongs to.
 */
@Service
public class Reservations {

  private final ReservationBook book;
  private final StockBook stock;
  private final StockMovements movements;
  private final Clock clock;
  private final TransactionTemplate transaction;
  private final ApplicationEventPublisher events;

  Reservations(
      ReservationBook book,
      StockBook stock,
      StockMovements movements,
      Clock clock,
      PlatformTransactionManager transactions,
      ApplicationEventPublisher events) {
    this.book = book;
    this.stock = stock;
    this.movements = movements;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
    this.events = events;
  }

  /** All lines or none. The same request sent again with its key holds nothing a second time. */
  public Reservation reserve(ReserveStock command) {
    UUID key = command.idempotencyKey();
    var earlier = book.findByKey(key);
    if (earlier.isPresent()) {
      return again(earlier.get(), command);
    }
    try {
      return transaction.execute(status -> holdNow(command));
    } catch (DuplicateKeyException sameMoment) {
      // The other request has waited for this one at the unique key, and finds it saved now.
      var first = book.findByKey(key);
      if (first.isPresent()) {
        return again(first.get(), command);
      }
      if (ReservationBook.isASecondForTheOrder(sameMoment)) {
        throw new ServiceException(
            InventoryErrorCode.ORDER_HOLDS_STOCK,
            "order " + command.order().value() + " holds stock already");
      }
      throw sameMoment;
    } catch (TooFew refused) {
      // Saved by another request with the same key while this one waited for a stock row: its answer.
      var first = book.findByKey(key);
      if (first.isPresent()) {
        return again(first.get(), command);
      }
      return Reservation.outOfStock(shortOf(command, refused.sku));
    }
  }

  public ReservationMove commit(ReservationId reservation) {
    return move(reservation, Move.COMMIT);
  }

  public ReservationMove release(ReservationId reservation) {
    return move(reservation, Move.RELEASE);
  }

  public ReservationMove consume(ReservationId reservation) {
    return move(reservation, Move.CONSUME);
  }

  /**
   * Brings back the units of a consumed reservation that passed the check after its parcel came back (#152): one
   * {@code RTO} movement for each version with at least one unit back, in the order of the locks, and none for a
   * version whose units were all written off. It holds the reservation's row first, as every move does, so a repeat
   * waits for the first and then finds it sent back.
   */
  public ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units) {
    return comeBack(reservation, units, Move.SEND_BACK, Reason.RTO);
  }

  /**
   * Brings back the units of a consumed reservation that passed the check after the shop accepted the return of its
   * order (#401): the same as {@link #sendBack}, to {@code RETURNED}, with one {@code RETURN} movement for each version
   * with at least one unit back.
   */
  public ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units) {
    return comeBack(reservation, units, Move.TAKE_BACK, Reason.RETURN);
  }

  private ReservationMove comeBack(ReservationId reservation, List<UnitsBack> units, Move move, Reason reason) {
    Map<UUID, Integer> back = new HashMap<>();
    for (UnitsBack each : units) {
      if (back.put(each.sku().value(), each.units()) != null) {
        throw new IllegalArgumentException("the units back name " + each.sku().value() + " twice");
      }
    }
    UUID id = reservation.value();
    return transaction.execute(
        status -> {
          Held held =
              book.hold(id)
                  .orElseThrow(
                      () ->
                          new ServiceException(
                              InventoryErrorCode.RESERVATION_NOT_FOUND, "no reservation " + id));
          List<ReservationBook.Line> lines = book.linesOf(id);
          checkUnitsBack(id, lines, back);
          if (!move.from().contains(held.status())) {
            return move.answerAt(held.status());
          }
          book.move(id, move.to());
          for (ReservationBook.Line line : lines) {
            int returned = back.get(line.skuId());
            if (returned > 0
                && movements
                    .write(Movement.Change.forOrder(line.skuId(), reason, returned, 0, held.orderId()))
                    .isEmpty()) {
              throw new IllegalStateException(
                  "the numbers of %s did not take %d units back".formatted(line.skuId(), returned));
            }
          }
          return new ReservationMove(MoveOutcome.DONE, move.to());
        });
  }

  /** The units back name each version of the reservation once, and nothing else, each within what it held. */
  private static void checkUnitsBack(UUID id, List<ReservationBook.Line> lines, Map<UUID, Integer> back) {
    if (lines.size() != back.size()) {
      throw new IllegalArgumentException(
          "reservation %s has %d versions, and the units back name %d".formatted(id, lines.size(), back.size()));
    }
    for (ReservationBook.Line line : lines) {
      Integer units = back.get(line.skuId());
      if (units == null) {
        throw new IllegalArgumentException("the units back leave out " + line.skuId() + " of reservation " + id);
      }
      if (units > line.quantity()) {
        throw new IllegalArgumentException(
            "reservation %s held %d units of %s, not %d".formatted(id, line.quantity(), line.skuId(), units));
      }
    }
  }

  private Reservation holdNow(ReserveStock command) {
    // The database keeps microseconds, so the first answer is the same as every later one.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Instant heldUntil = now.plus(Duration.ofMinutes(command.holdMinutes()));
    UUID order = command.order().value();
    UUID id = book.add(command.idempotencyKey(), order, command.holdMinutes(), now, heldUntil);
    book.addLines(id, command.lines());
    for (ReserveStock.Line line : inLockOrder(command.lines())) {
      UUID sku = line.sku().value();
      movements
          .write(Movement.Change.forOrder(sku, Reason.RESERVE, 0, line.quantity(), order))
          .orElseThrow(() -> new TooFew(sku));
    }
    return Reservation.reserved(new ReservationId(id), heldUntil);
  }

  private static List<ReserveStock.Line> inLockOrder(List<ReserveStock.Line> lines) {
    return lines.stream()
        .sorted(Comparator.comparing(line -> line.sku().value(), LockOrder.OF_POSTGRESQL))
        .toList();
  }

  private static Reservation again(StoredReservation earlier, ReserveStock command) {
    if (!earlier.isFor(command)) {
      throw new ServiceException(
          InventoryErrorCode.IDEMPOTENCY_KEY_REUSED,
          "key " + command.idempotencyKey() + " was used for another reservation");
    }
    return earlier.answer();
  }

  /**
   * Every version of the request that has too few units free now, in the order asked. When units arrived
   * since the refusal and none has too few any more, the one that was refused.
   */
  private List<SkuId> shortOf(ReserveStock command, UUID refused) {
    List<UUID> skus = command.lines().stream().map(line -> line.sku().value()).toList();
    Map<UUID, Stock> now =
        Stock.ofEach(skus, stock.stockOf(skus)).stream()
            .collect(Collectors.toMap(Stock::skuId, Function.identity()));
    List<SkuId> tooFew =
        command.lines().stream()
            .filter(line -> now.get(line.sku().value()).available() < line.quantity())
            .map(ReserveStock.Line::sku)
            .toList();
    return tooFew.isEmpty() ? List.of(new SkuId(refused)) : tooFew;
  }

  /**
   * Takes the lock of the reservation first and of its stock rows after it, as reserving does, so that two
   * moves of one reservation wait for each other, and a repeated one changes nothing.
   */
  private ReservationMove move(ReservationId reservation, Move move) {
    UUID id = reservation.value();
    return transaction.execute(
        status -> {
          Held held =
              book.hold(id)
                  .orElseThrow(
                      () ->
                          new ServiceException(
                              InventoryErrorCode.RESERVATION_NOT_FOUND, "no reservation " + id));
          if (!move.from().contains(held.status())) {
            return move.answerAt(held.status());
          }
          moveHeld(id, move, held);
          return new ReservationMove(MoveOutcome.DONE, move.to());
        });
  }

  /** For the sweeper: active reservations whose hold ended before {@code before}, at most {@code most}. */
  List<UUID> activeHeldUntilBefore(Instant before, int most) {
    return book.activeHeldUntilBefore(before, most);
  }

  /**
   * For the sweeper: gives back a reservation that it found, when it is still active and its hold still ended
   * before {@code before}, which it looks at again under the reservation's lock. A commit or a release that
   * came first wins, and then this changes nothing.
   *
   * @return whether it gave the reservation back
   */
  boolean expire(UUID reservation, Instant before) {
    return transaction.execute(
        status -> {
          var found = book.hold(reservation);
          if (found.isEmpty()) {
            return false;
          }
          Held held = found.get();
          if (held.status() != ReservationStatus.ACTIVE || !held.heldUntil().isBefore(before)) {
            return false;
          }
          moveHeld(reservation, Move.RELEASE, held);
          events.publishEvent(
              new ReservationExpired(
                  new ReservationId(reservation), new OrderId(held.orderId()), held.heldUntil()));
          return true;
        });
  }

  /** Moves a reservation whose lock this transaction holds, with the movement of each line. */
  private void moveHeld(UUID id, Move move, Held held) {
    book.move(id, move.to());
    for (ReservationBook.Line line : book.linesOf(id)) {
      var change = stockChange(move, line, held.orderId());
      if (change != null && movements.write(change).isEmpty()) {
        throw new IllegalStateException(
            "the numbers of %s do not hold the %d units of reservation %s"
                .formatted(line.skuId(), line.quantity(), id));
      }
    }
  }

  /** What a move does to the numbers of one line. A commit keeps them as they are. */
  private static Movement.@Nullable Change stockChange(
      Move move, ReservationBook.Line line, UUID order) {
    int units = line.quantity();
    return switch (move) {
      case COMMIT -> null;
      case RELEASE -> Movement.Change.forOrder(line.skuId(), Reason.RELEASE, 0, -units, order);
      case CONSUME -> Movement.Change.forOrder(line.skuId(), Reason.SALE, -units, -units, order);
      case SEND_BACK, TAKE_BACK ->
          throw new IllegalArgumentException("a reservation comes back only through sendBack or takeBack");
    };
  }

  /** A version had too few units free, and the database undid the whole reservation. */
  private static final class TooFew extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final UUID sku;

    TooFew(UUID sku) {
      super("too few units of " + sku + " are free", null, false, false);
      this.sku = sku;
    }
  }
}
