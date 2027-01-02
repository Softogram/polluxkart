package com.polluxkart.order.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * The days in which a shopper may ask to return a delivered order (#151): counted in days of India, from the day of
 * delivery to the end of the last day. An order delivered on 2 January with a window of 7 days may be asked to return
 * until 23:59:59 on 9 January, IST, and no longer from 00:00:00 on 10 January. The day of delivery is the one that the
 * admin gave (#455), whenever they pressed. Pure: it reads no clock, and the caller gives it the day. The designs:
 * docs/design/low-level/issue-151-returns.md and issue-455-day-of-delivery.md.
 *
 * @param lastDay the last day of India on which a return may be asked for
 * @param closesAt the first moment after it, when the window is over
 */
public record ReturnWindow(LocalDate lastDay, Instant closesAt) {

  /** India's time, in which the shop's days are counted, as invoices count their financial year. */
  public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  public ReturnWindow {
    Objects.requireNonNull(lastDay, "lastDay");
    Objects.requireNonNull(closesAt, "closesAt");
  }

  /**
   * The window of an order delivered on this day.
   *
   * @param deliveredOn the day of India on which the courier delivered it
   * @param days how many days after the day of delivery, at least 1
   */
  public static ReturnWindow of(LocalDate deliveredOn, int days) {
    if (days < 1) {
      throw new IllegalArgumentException("a return window has at least one day, not " + days);
    }
    LocalDate last = deliveredOn.plusDays(days);
    return new ReturnWindow(last, last.plusDays(1).atStartOfDay(INDIA).toInstant());
  }

  /** Whether a return may be asked for at this moment: before the window closes. */
  public boolean isOpenAt(Instant now) {
    return now.isBefore(closesAt);
  }
}
