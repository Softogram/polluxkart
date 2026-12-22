package com.polluxkart.order.internal;

import com.polluxkart.shared.OurShop;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Order numbers such as PK2612-00042: two letters of the shop's name, the year and month in India when the order was
 * placed, a dash, and a running number of at least five digits that never starts again. It is no invoice number, which GST wants without gaps for
 * each financial year (delegated choice, 2026-12-22, "Placing an order").
 */
final class OrderNumber {

  static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
  private static final DateTimeFormatter YEAR_AND_MONTH = DateTimeFormatter.ofPattern("yyMM").withZone(INDIA);

  private OrderNumber() {}

  /** The letters, and the year and month in India, such as PK2612. */
  static String prefix(Instant placedAt) {
    return OurShop.LETTERS + YEAR_AND_MONTH.format(placedAt);
  }

  /** The whole number, with the next running number of the database's sequence. */
  static String of(Instant placedAt, long running) {
    if (running < 1) {
      throw new IllegalArgumentException("a running number starts at 1, not " + running);
    }
    return prefix(placedAt) + "-" + String.format("%05d", running);
  }
}
