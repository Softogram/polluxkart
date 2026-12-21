package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.inventory.internal.LowStockLimit;
import com.polluxkart.inventory.internal.Movement;
import com.polluxkart.inventory.internal.Reason;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * When one movement makes a version run low, for every kind of movement, also those that only orders,
 * shipping and returns will write. With a limit of 3, 3 can still be sold is low and 4 is not.
 */
class RunningLowTest {

  @ParameterizedTest(name = "{0} {1} and {2} held, to {3} and {4} held: {5}")
  @CsvSource(
      textBlock =
          """
          RECEIPT,     5,  0, 5, 0, false
          ADJUSTMENT, -1,  0, 3, 0, true
          ADJUSTMENT, -1,  0, 4, 0, false
          ADJUSTMENT, -1,  0, 2, 0, false
          ADJUSTMENT, -10, 0, 0, 0, true
          RESERVE,     0,  2, 6, 3, true
          RESERVE,     0,  1, 6, 2, false
          RELEASE,     0, -1, 6, 3, false
          SALE,       -1, -1, 3, 0, false
          RETURN,      1,  0, 3, 0, false
          RTO,         1,  0, 4, 0, false
          """)
  void aMovementRunsLowWhenItCrossesTheLimit(
      Reason reason,
      int deltaOnHand,
      int deltaReserved,
      int onHandAfter,
      int reservedAfter,
      boolean ranLow) {
    Movement movement =
        new Movement(
            UUID.randomUUID(),
            Instant.EPOCH,
            UUID.randomUUID(),
            reason,
            null,
            deltaOnHand,
            deltaReserved,
            onHandAfter,
            reservedAfter,
            null,
            null,
            null,
            null);

    assertThat(movement.ranLow(new LowStockLimit(3, 0))).isEqualTo(ranLow);
  }

  /** With a limit of 0, a version runs low only when nothing is left to sell. */
  @ParameterizedTest
  @CsvSource({"-1, 1, false", "-1, 0, true", "-2, 0, true"})
  void withALimitOfZeroOnlySellingOutCounts(int change, int after, boolean ranLow) {
    Movement movement =
        new Movement(
            UUID.randomUUID(),
            Instant.EPOCH,
            UUID.randomUUID(),
            Reason.ADJUSTMENT,
            null,
            change,
            0,
            after,
            0,
            null,
            null,
            null,
            null);

    assertThat(movement.ranLow(new LowStockLimit(0, 0))).isEqualTo(ranLow);
  }
}
