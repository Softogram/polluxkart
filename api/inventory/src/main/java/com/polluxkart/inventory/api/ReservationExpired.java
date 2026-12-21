package com.polluxkart.inventory.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;

/**
 * The sweeper gave back the units of a reservation that stayed active long past its hold, so its order holds
 * no stock any more. It comes in the transaction of that release, and never for a release that the order
 * service asked for. Order will listen (E13-05).
 *
 * @param reservation the reservation that was given back
 * @param order the order that it held stock for
 * @param heldUntil when its hold ended
 */
public record ReservationExpired(ReservationId reservation, OrderId order, Instant heldUntil) {}
