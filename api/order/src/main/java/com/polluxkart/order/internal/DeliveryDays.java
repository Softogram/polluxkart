package com.polluxkart.order.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * The days that an admin may give as the day on which the courier delivered a parcel (#455): from the day on which it
 * left the shop to today, both days of India. Pure: it reads no clock, and the caller gives it the moments. The move
 * that delivers checks a day with it ({@link OrderStates}), and the admin's page offers the same days from it, so the
 * two never disagree. The design: docs/design/low-level/issue-455-day-of-delivery.md.
 *
 * @param earliest the day of India on which the parcel left: a courier delivers nothing before it has it
 * @param latest today in India: nobody records a delivery that has not happened yet
 */
public record DeliveryDays(LocalDate earliest, LocalDate latest) {

  public DeliveryDays {
    Objects.requireNonNull(earliest, "earliest");
    Objects.requireNonNull(latest, "latest");
  }

  /**
   * The days of a parcel that left at this moment, as they stand at the moment {@code now}.
   *
   * @param left when the order moved to SHIPPED, or its replacement to REPLACEMENT_SHIPPED
   */
  public static DeliveryDays of(Instant left, Instant now) {
    return new DeliveryDays(dayOf(left), dayOf(now));
  }

  /** The day in India of this moment. */
  public static LocalDate dayOf(Instant moment) {
    return LocalDate.ofInstant(moment, ReturnWindow.INDIA);
  }

  /**
   * Why this day cannot be the day of the delivery, or nothing when it can: a day before the parcel left first, then a
   * day after today.
   */
  public Optional<OrderErrorCode> refusalOf(LocalDate day) {
    if (day.isBefore(earliest)) {
      return Optional.of(OrderErrorCode.DELIVERED_BEFORE_SHIPPING);
    }
    if (day.isAfter(latest)) {
      return Optional.of(OrderErrorCode.DELIVERED_IN_THE_FUTURE);
    }
    return Optional.empty();
  }
}
