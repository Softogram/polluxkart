package com.polluxkart.inventory.internal;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One change of a stock number. It is never changed or deleted.
 *
 * @param onHandAfter on hand right after it
 * @param reservedAfter reserved right after it
 * @param actorId the admin who made it, or null when the shop did it for an order
 * @param note what an admin wrote about it
 * @param idempotencyKey made by the admin's form, so that sending it twice counts once
 */
public record Movement(
    UUID id,
    Instant createdAt,
    UUID skuId,
    Reason reason,
    @Nullable Cause cause,
    int deltaOnHand,
    int deltaReserved,
    int onHandAfter,
    int reservedAfter,
    @Nullable UUID actorId,
    @Nullable UUID orderId,
    @Nullable String note,
    @Nullable UUID idempotencyKey) {

  /** What shoppers could still buy right after it. */
  public int availableAfter() {
    return onHandAfter - reservedAfter;
  }

  /**
   * What shoppers could still buy right before it. The database wrote the numbers after it while it held
   * the stock row, so no other movement came in between.
   */
  public int availableBefore() {
    return availableAfter() - (deltaOnHand - deltaReserved);
  }

  /** Whether it made the version run low: above the limit before it, and at the limit or below after it. */
  public boolean ranLow(LowStockLimit limit) {
    return !limit.isLow(availableBefore()) && limit.isLow(availableAfter());
  }

  /** Whether it is what an admin asks for a second time. */
  boolean isThe(Change change) {
    return skuId.equals(change.skuId())
        && reason == change.reason()
        && cause == change.cause()
        && deltaOnHand == change.deltaOnHand()
        && Objects.equals(note, change.note())
        && Objects.equals(actorId, change.actorId());
  }

  /** What an admin asks for. The database adds the rest. */
  public record Change(
      UUID skuId,
      Reason reason,
      @Nullable Cause cause,
      int deltaOnHand,
      UUID actorId,
      @Nullable String note,
      UUID idempotencyKey) {}
}
