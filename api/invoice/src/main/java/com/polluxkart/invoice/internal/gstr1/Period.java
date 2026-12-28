package com.polluxkart.invoice.internal.gstr1;

import com.polluxkart.invoice.internal.FinancialYear;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The months that one return is for, from midnight to midnight in India. The servers' clocks run in UTC, five and a
 * half hours behind.
 *
 * @param last the same month for a return of one month
 */
public record Period(YearMonth first, YearMonth last) {

  private static final DateTimeFormatter IN_WORDS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

  /** How often a shop files GSTR-1. */
  public enum Span {
    MONTH,
    /** January to March, April to June, July to September, or October to December. */
    QUARTER
  }

  /** @param month the month itself, or any month of the quarter */
  public static Period of(YearMonth month, Span span) {
    return switch (span) {
      case MONTH -> new Period(month, month);
      case QUARTER -> {
        YearMonth first = month.minusMonths((month.getMonthValue() - 1) % 3);
        yield new Period(first, first.plusMonths(2));
      }
    };
  }

  /** The first moment in it. */
  public Instant since() {
    return startOf(first);
  }

  /** The first moment after it. */
  public Instant until() {
    return startOf(last.plusMonths(1));
  }

  private static Instant startOf(YearMonth month) {
    return month.atDay(1).atStartOfDay(FinancialYear.INDIA).toInstant();
  }

  boolean isOverAt(Instant moment) {
    return !moment.isBefore(until());
  }

  /** Such as 2026-12, or 2026-10 to 2026-12. */
  public String inShort() {
    return first.equals(last) ? first.toString() : first + " to " + last;
  }

  /** Such as December 2026, or October 2026 to December 2026. */
  String inWords() {
    return first.equals(last) ? IN_WORDS.format(first) : IN_WORDS.format(first) + " to " + IN_WORDS.format(last);
  }
}
