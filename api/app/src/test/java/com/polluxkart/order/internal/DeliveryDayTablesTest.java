package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The rules that the database keeps for the day of a delivery (#455), whatever the program does: each row of the
 * history is sent as {@code pk_app}, the login of the running shop, straight to the database, at a moment of the test's
 * choosing, and breaks one rule only. The orders are walked, with one line of one phone. The ids are those of
 * docs/design/test/issue-455-day-of-delivery.md.
 */
@IntegrationTest
class DeliveryDayTablesTest {

  private static final UserId ADMIN = new UserId(UUID.fromString("00000000-0000-4000-8000-000000000455"));

  private static final String OF_A_DELIVERY = "order_status_history_delivered_on_of_a_delivery";
  private static final String NOT_AFTER_THE_MOVE = "order_status_history_delivered_on_not_after_the_move";
  private static final String NOT_BEFORE_SHIPPING = "order_status_history_delivered_on_not_before_shipping";

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  /**
   * T1: a delivery of the sale or of the replacement carries its day, and no other move carries one: not a move to
   * SHIPPED, and not a declined return, which moves to DELIVERED and delivers nothing. Nothing moves then.
   */
  @Test
  void exactlyADeliveryCarriesADay() {
    Placed shipped = walk().at(OrderStatus.SHIPPED, false, shopper(), ADMIN);
    Placed packed = walk().at(OrderStatus.PACKED, false, shopper(), ADMIN);
    UUID shipping = ShipRequestRows.write(database, packed.id(), ADMIN);
    Placed asked = walk().at(OrderStatus.RETURN_REQUESTED, false, shopper(), ADMIN);
    Placed replacing = walk().at(OrderStatus.REPLACEMENT_SHIPPED, false, shopper(), ADMIN);
    Instant now = Instant.now();
    LocalDate today = DeliveryDays.dayOf(now);

    assertThatThrownBy(() -> move(shipped, "SHIPPED", "DELIVERED", null, UUID.randomUUID(), now, null))
        .as("a delivery without its day")
        .hasMessageContaining(OF_A_DELIVERY);
    assertThatThrownBy(() -> move(replacing, "REPLACEMENT_SHIPPED", "REPLACED", null, UUID.randomUUID(), now, null))
        .as("a delivered replacement without its day")
        .hasMessageContaining(OF_A_DELIVERY);
    assertThatThrownBy(() -> move(packed, "PACKED", "SHIPPED", null, shipping, now, today))
        .as("a move to SHIPPED with a day")
        .hasMessageContaining(OF_A_DELIVERY);
    assertThatThrownBy(
            () -> move(asked, "RETURN_REQUESTED", "DELIVERED", "It was not broken.", UUID.randomUUID(), now, today))
        .as("a declined return with a day")
        .hasMessageContaining(OF_A_DELIVERY);
    assertThat(statusOf(shipped)).isEqualTo("SHIPPED");
    assertThat(statusOf(replacing)).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(statusOf(packed)).isEqualTo("PACKED");
    assertThat(statusOf(asked)).isEqualTo("RETURN_REQUESTED");

    move(shipped, "SHIPPED", "DELIVERED", null, UUID.randomUUID(), now, today);
    move(replacing, "REPLACEMENT_SHIPPED", "REPLACED", null, UUID.randomUUID(), now, today);
    move(packed, "PACKED", "SHIPPED", null, shipping, now, null);
    move(asked, "RETURN_REQUESTED", "DELIVERED", "It was not broken.", UUID.randomUUID(), now, null);

    assertThat(statusOf(shipped)).isEqualTo("DELIVERED");
    assertThat(statusOf(replacing)).isEqualTo("REPLACED");
    assertThat(statusOf(packed)).isEqualTo("SHIPPED");
    assertThat(statusOf(asked)).isEqualTo("DELIVERED");
  }

  /**
   * T2: the day is a day of India, from the day the parcel left to the day of the press. The parcel leaves half an
   * hour after midnight in India and the press comes a quarter of an hour later, both still the day before in UTC. The
   * day before is refused, although it is the day in UTC that the parcel left on, and the day after too; the day itself
   * is taken, although in UTC it comes after the press.
   */
  @Test
  void theDayIsADayOfIndiaFromLeavingToThePress() {
    LocalDate day = DeliveryDays.dayOf(Instant.now()).plusDays(2);
    Instant left = india(day, LocalTime.of(0, 30));
    Instant pressed = india(day, LocalTime.of(0, 45));
    assertThat(pressed.atOffset(ZoneOffset.UTC).toLocalDate()).isEqualTo(day.minusDays(1));
    Placed order = walk().at(OrderStatus.PACKED, false, shopper(), ADMIN);
    move(order, "PACKED", "SHIPPED", null, ShipRequestRows.write(database, order.id(), ADMIN), left, null);

    assertThatThrownBy(() -> move(order, "SHIPPED", "DELIVERED", null, UUID.randomUUID(), pressed, day.minusDays(1)))
        .as("before it left")
        .hasMessageContaining(NOT_BEFORE_SHIPPING);
    assertThatThrownBy(() -> move(order, "SHIPPED", "DELIVERED", null, UUID.randomUUID(), pressed, day.plusDays(1)))
        .as("after the press")
        .hasMessageContaining(NOT_AFTER_THE_MOVE);
    assertThat(statusOf(order)).isEqualTo("SHIPPED");

    move(order, "SHIPPED", "DELIVERED", null, UUID.randomUUID(), pressed, day);

    assertThat(statusOf(order)).isEqualTo("DELIVERED");
  }

  /**
   * T3: a delivered replacement counts from the day on which the replacement left, not the sale: a day after the sale
   * left and before the replacement did is refused.
   */
  @Test
  void aReplacementIsDeliveredOnlyAfterItLeft() {
    Placed due = walk().at(OrderStatus.REPLACEMENT_DUE, false, shopper(), ADMIN);
    LocalDate day = DeliveryDays.dayOf(Instant.now()).plusDays(2);
    move(
        due,
        "REPLACEMENT_DUE",
        "REPLACEMENT_SHIPPED",
        null,
        ReplacementShipRequestRows.write(database, due.id(), ADMIN),
        india(day, LocalTime.of(10, 0)),
        null);
    Instant pressed = india(day, LocalTime.of(11, 0));

    assertThatThrownBy(
            () -> move(due, "REPLACEMENT_SHIPPED", "REPLACED", null, UUID.randomUUID(), pressed, day.minusDays(1)))
        .as("after the sale left, before the replacement did")
        .hasMessageContaining(NOT_BEFORE_SHIPPING);
    assertThat(statusOf(due)).isEqualTo("REPLACEMENT_SHIPPED");

    move(due, "REPLACEMENT_SHIPPED", "REPLACED", null, UUID.randomUUID(), pressed, day);

    assertThat(statusOf(due)).isEqualTo("REPLACED");
  }

  // Helpers.

  /** A move by an admin, written by hand at this moment, with this day of delivery or none. */
  private void move(
      Placed order,
      String from,
      String to,
      @Nullable String note,
      UUID key,
      Instant at,
      @Nullable LocalDate deliveredOn) {
    database.update(
        """
        INSERT INTO orders.order_status_history
            (order_id, from_status, to_status, actor, actor_id, note, move_key, at, delivered_on)
        VALUES (?, ?, ?, 'ADMIN', ?, ?, ?, ?, ?)
        """,
        order.id().value(),
        from,
        to,
        ADMIN.value(),
        note,
        key,
        Timestamp.from(at),
        deliveredOn);
  }

  private String statusOf(Placed order) {
    return database.queryForObject("SELECT status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private OrderWalk walk() {
    return new OrderWalk(database, transactions, states);
  }

  private static UserId shopper() {
    return new UserId(UUID.randomUUID());
  }

  private static Instant india(LocalDate day, LocalTime time) {
    return LocalDateTime.of(day, time).atZone(ReturnWindow.INDIA).toInstant();
  }
}
