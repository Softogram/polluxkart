package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.StockLow;
import com.polluxkart.inventory.internal.persistence.LowStockLimits;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.polluxkart.shared.SkuId;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one way to change a stock number, whoever does it: an admin today, orders, shipping and returns
 * later. A test makes sure that nothing else writes a movement, because each one must pass the check for
 * low stock here.
 */
@Component
public class StockMovements {

  private final StockBook book;
  private final LowStockLimits limits;
  private final ApplicationEventPublisher events;

  StockMovements(StockBook book, LowStockLimits limits, ApplicationEventPublisher events) {
    this.book = book;
    this.limits = limits;
    this.events = events;
  }

  /**
   * Adds the movement, and publishes {@link StockLow} when it made the version run low. Both happen in the
   * transaction of the caller, so the event is never lost, and never sent for a movement that was undone.
   *
   * @return the movement with the numbers after it, or nothing when a number would fall below zero or below
   *     what is held for orders. PostgreSQL then accepts nothing more in this transaction
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Movement> write(Movement.Change change) {
    Optional<Movement> written = book.write(change);
    written.ifPresent(this::tellWhenLow);
    return written;
  }

  private void tellWhenLow(Movement movement) {
    LowStockLimit limit = limits.read();
    if (movement.ranLow(limit)) {
      events.publishEvent(
          new StockLow(
              new SkuId(movement.skuId()),
              movement.availableAfter(),
              movement.onHandAfter(),
              movement.reservedAfter(),
              limit.units(),
              movement.id(),
              movement.createdAt()));
    }
  }
}
