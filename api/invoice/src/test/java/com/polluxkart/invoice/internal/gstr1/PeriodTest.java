package com.polluxkart.invoice.internal.gstr1;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.invoice.internal.FinancialYear;
import java.time.Instant;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Which months a return is for, and when they begin and end in India (#158). The ids are those of the test plan. */
class PeriodTest {

  /** P1: midnight in India is 18:30 the day before in UTC. */
  @ParameterizedTest
  @CsvSource({
    "2026-12, MONTH,   2026-11-30T18:30:00Z, 2026-12-31T18:30:00Z",
    "2027-02, MONTH,   2027-01-31T18:30:00Z, 2027-02-28T18:30:00Z",
    "2028-02, MONTH,   2028-01-31T18:30:00Z, 2028-02-29T18:30:00Z",
    "2026-12, QUARTER, 2026-09-30T18:30:00Z, 2026-12-31T18:30:00Z",
    "2027-01, QUARTER, 2026-12-31T18:30:00Z, 2027-03-31T18:30:00Z",
  })
  void itRunsFromMidnightToMidnightInIndia(YearMonth month, Period.Span span, Instant since, Instant until) {
    Period period = Period.of(month, span);

    assertThat(period.since()).isEqualTo(since);
    assertThat(period.until()).isEqualTo(until);
    assertThat(period.isOverAt(until.minusMillis(1))).isFalse();
    assertThat(period.isOverAt(until)).isTrue();
  }

  /** P2: each month of a year, and the quarter that it is in. */
  @ParameterizedTest
  @CsvSource({
    "1, 1, 3", "2, 1, 3", "3, 1, 3", "4, 4, 6", "5, 4, 6", "6, 4, 6",
    "7, 7, 9", "8, 7, 9", "9, 7, 9", "10, 10, 12", "11, 10, 12", "12, 10, 12"
  })
  void everyMonthIsInOneQuarterOfOneFinancialYear(int month, int first, int last) {
    Period quarter = Period.of(YearMonth.of(2026, month), Period.Span.QUARTER);

    assertThat(quarter).isEqualTo(new Period(YearMonth.of(2026, first), YearMonth.of(2026, last)));
    // The numbers begin again with each financial year, so a quarter must never hold the numbers of two.
    assertThat(FinancialYear.of(quarter.since())).isEqualTo(FinancialYear.of(quarter.until().minusMillis(1)));
  }

  /** P3: its names in the history of changes, in the name of the file and in the read-me. */
  @Test
  void itIsNamedByItsMonths() {
    Period month = Period.of(YearMonth.of(2026, 12), Period.Span.MONTH);
    Period quarter = Period.of(YearMonth.of(2026, 12), Period.Span.QUARTER);

    assertThat(month.inShort()).isEqualTo("2026-12");
    assertThat(month.inWords()).isEqualTo("December 2026");
    assertThat(quarter.inShort()).isEqualTo("2026-10 to 2026-12");
    assertThat(quarter.inWords()).isEqualTo("October 2026 to December 2026");
  }
}
