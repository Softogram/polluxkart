package com.polluxkart.inventory.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.internal.persistence.LowStockLimits;
import com.polluxkart.inventory.internal.persistence.ReservationBook;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * {@link Reservations} built by hand, with a part that the running shop does not have: a stand-in that fails
 * in the middle of a reservation, or a clock that counts nanoseconds. It lives in the package of inventory's
 * own classes, so that it can build them.
 */
@IntegrationTest
class ReservationsByHandTest {

  @Autowired private ReservationBook reservationBook;
  @Autowired private StockBook stockBook;
  @Autowired private LowStockLimits limits;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private Clock clock;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private JdbcTemplate database;

  @Test
  void aFailureAfterTheFirstLineHoldsNothing() {
    var a = new SkuId(UUID.randomUUID());
    var b = new SkuId(UUID.randomUUID());
    receive(a, 5);
    receive(b, 5);
    var failsSecond =
        new StockMovements(stockBook, limits, events) {
          private int writes;

          @Override
          public Optional<Movement> write(Movement.Change change) {
            if (++writes == 2) {
              throw new DataAccessResourceFailureException("the database went away");
            }
            return super.write(change);
          }
        };
    var reservations = new Reservations(reservationBook, stockBook, failsSecond, clock, transactions, events);
    var command =
        new ReserveStock(
            UUID.randomUUID(),
            new OrderId(UUID.randomUUID()),
            List.of(new ReserveStock.Line(a, 2), new ReserveStock.Line(b, 2)),
            30);

    assertThatThrownBy(() -> reservations.reserve(command))
        .isInstanceOf(DataAccessResourceFailureException.class);

    for (SkuId sku : List.of(a, b)) {
      assertThat(numbers(sku)).isEqualTo("5 on hand, 0 held");
      assertThat(count("SELECT count(*) FROM inventory.stock_movements WHERE sku_id = ?", sku.value()))
          .isEqualTo(1);
      assertThat(count("SELECT count(*) FROM inventory.stock_reservation_lines WHERE sku_id = ?", sku.value()))
          .isZero();
    }
    assertThat(
            count(
                "SELECT count(*) FROM inventory.stock_reservations WHERE idempotency_key = ?",
                command.idempotencyKey()))
        .isZero();

    // Its partner: the same request without the failure holds both lines.
    var working = new StockMovements(stockBook, limits, events);
    var held = new Reservations(reservationBook, stockBook, working, clock, transactions, events).reserve(command);
    assertThat(held.outcome()).isEqualTo(ReservationOutcome.RESERVED);
    assertThat(numbers(a)).isEqualTo("5 on hand, 2 held");
    assertThat(numbers(b)).isEqualTo("5 on hand, 2 held");
  }

  /**
   * The database keeps microseconds. An answer that kept the nanoseconds of the clock would differ from the
   * same answer read back, when the same request comes again.
   */
  @Test
  void aClockWithNanosecondsAnswersTheSameRequestTheSameTwice() {
    var sku = new SkuId(UUID.randomUUID());
    receive(sku, 5);
    Clock fine = Clock.fixed(Instant.parse("2026-12-21T10:00:00.123456789Z"), ZoneOffset.UTC);
    var reservations =
        new Reservations(reservationBook, stockBook, new StockMovements(stockBook, limits, events), fine, transactions, events);
    var command =
        new ReserveStock(
            UUID.randomUUID(), new OrderId(UUID.randomUUID()), List.of(new ReserveStock.Line(sku, 1)), 30);

    var first = reservations.reserve(command);
    var second = reservations.reserve(command);

    assertThat(first.heldUntil()).isEqualTo(Instant.parse("2026-12-21T10:30:00.123456Z"));
    assertThat(second).isEqualTo(first);
    assertThat(numbers(sku)).isEqualTo("5 on hand, 1 held");
  }

  private void receive(SkuId sku, int units) {
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, actor_id, idempotency_key)
        VALUES (?, 'RECEIPT', ?, gen_random_uuid(), gen_random_uuid())
        """,
        sku.value(),
        units);
  }

  private String numbers(SkuId sku) {
    return database.queryForObject(
        "SELECT on_hand || ' on hand, ' || reserved || ' held' FROM inventory.stock WHERE sku_id = ?",
        String.class,
        sku.value());
  }

  private long count(String sql, Object value) {
    return database.queryForObject(sql, Long.class, value);
  }
}
