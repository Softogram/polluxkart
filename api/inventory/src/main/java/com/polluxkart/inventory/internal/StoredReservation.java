package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A reservation as the database keeps it.
 *
 * @param lines units of each version
 */
public record StoredReservation(
    UUID id,
    UUID idempotencyKey,
    UUID orderId,
    ReservationStatus status,
    int holdMinutes,
    Instant heldUntil,
    Map<UUID, Integer> lines) {

  public StoredReservation {
    lines = Map.copyOf(lines);
  }

  /** Whether the request is the one that made it, sent again. The order of the lines does not matter. */
  boolean isFor(ReserveStock command) {
    Map<UUID, Integer> asked =
        command.lines().stream()
            .collect(Collectors.toMap(line -> line.sku().value(), ReserveStock.Line::quantity));
    return orderId.equals(command.order().value())
        && holdMinutes == command.holdMinutes()
        && lines.equals(asked);
  }

  /** What the request that made it hears when it comes again: held, or given back since. */
  Reservation answer() {
    var reservation = new ReservationId(id);
    return status == ReservationStatus.RELEASED
        ? Reservation.released(reservation, heldUntil)
        : Reservation.reserved(reservation, heldUntil);
  }
}
