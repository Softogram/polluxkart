package com.polluxkart.invoice.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * A financial year of India, from 1 April to 31 March by the clocks there. The servers' clocks run in UTC, five and a
 * half hours behind.
 *
 * @param begins the calendar year of its 1 April, so 2026 for 2026-27
 */
public record FinancialYear(int begins) {

  public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  public static FinancialYear of(Instant moment) {
    // January to March belong to the year that began before them.
    return new FinancialYear(LocalDate.ofInstant(moment, INDIA).minusMonths(3).getYear());
  }

  /** As an invoice number writes it, such as 26-27. */
  String inShort() {
    return "%02d-%02d".formatted(begins % 100, (begins + 1) % 100);
  }
}
