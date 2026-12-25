package com.polluxkart.invoice.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.ServiceException;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The financial year of a moment, and the number that an invoice gets in it. The ids are those of the test plan,
 * docs/design/test/issue-155-issue-invoices-gapless-numbering.md, and for credit notes
 * docs/design/test/issue-157-credit-notes.md.
 */
class InvoiceNumberTest {

  /** Y1: midnight in India is 18:30 in UTC, by which the servers' clocks run. */
  @ParameterizedTest
  @CsvSource({
    // The last moments of 31 March and the first of 1 April.
    "2027-03-31T18:29:59Z,           2026, 26-27",
    "2027-03-31T18:29:59.999999999Z, 2026, 26-27",
    "2027-03-31T18:30:00Z,           2027, 27-28",
    // The day in UTC is still 31 March, and in India it is 1 April.
    "2027-03-31T23:59:59Z,           2027, 27-28",
    // A new calendar year changes nothing.
    "2026-12-31T18:30:00Z,           2026, 26-27",
    "2027-01-01T12:00:00Z,           2026, 26-27",
    // The last day of a February of 29 days, and of the months that have more days than the one three before.
    "2028-02-29T12:00:00Z,           2027, 27-28",
    "2027-05-31T12:00:00Z,           2027, 27-28",
    // Two digits each, also at the turn of a century.
    "2008-06-01T00:00:00Z,           2008, 08-09",
    "2099-06-01T00:00:00Z,           2099, 99-00",
  })
  void theFinancialYearIsThatOfTheDayInIndia(Instant moment, int begins, String inShort) {
    FinancialYear year = FinancialYear.of(moment);

    assertThat(year).isEqualTo(new FinancialYear(begins));
    assertThat(year.inShort()).isEqualTo(inShort);
  }

  /** Y2: at least six digits, and a seventh where 16 signs have room for it. */
  @ParameterizedTest
  @CsvSource({
    "PK,  1,       PK/26-27/000001",
    "PK,  123,     PK/26-27/000123",
    "PK,  999999,  PK/26-27/999999",
    "PK,  1000000, PK/26-27/1000000",
    "P,   1000000, P/26-27/1000000",
    "P,  10000000, P/26-27/10000000",
    "PKT, 999999,  PKT/26-27/999999",
  })
  void aNumberHasThePrefixTheYearAndItsPlace(String prefix, long running, String number) {
    assertThat(InvoiceNumber.of(prefix, new FinancialYear(2026), running)).isEqualTo(number);
    assertThat(number.length()).isLessThanOrEqualTo(16);
  }

  /** Y3 */
  @ParameterizedTest
  @CsvSource({"PKT, 1000000", "PK, 10000000", "P, 100000000"})
  void aNumberOfSeventeenSignsIsRefused(String prefix, long running) {
    assertThatThrownBy(() -> InvoiceNumber.of(prefix, new FinancialYear(2026), running))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_NUMBERS_USED_UP));
  }

  /** Y1 of #157: a credit note's number has the same form, and room for 9,999,999 of them in a year. */
  @ParameterizedTest
  @CsvSource({"12, CN/26-27/000012", "9999999, CN/26-27/9999999"})
  void aCreditNoteHasANumberOfItsOwnSeries(long running, String number) {
    assertThat(InvoiceNumber.of(CreditNotes.PREFIX, new FinancialYear(2026), running)).isEqualTo(number);
    assertThat(number.length()).isLessThanOrEqualTo(16);
  }

  /** Y2 of #157: a sale of 2026-27 can be taken back until the end of 30 November 2027 in India. */
  @ParameterizedTest
  @CsvSource({
    "2027-03-31T18:29:59Z,    false",
    "2027-11-30T18:29:59.999Z, false",
    "2027-11-30T18:30:00Z,    true",
    "2028-06-01T00:00:00Z,    true",
  })
  void aCreditNoteIsLateAfterThirtyNovember(Instant moment, boolean late) {
    assertThat(new FinancialYear(2026).isLateForACreditNote(moment)).isEqualTo(late);
  }

  /** Y4: the days of the list, which an admin may name as they like. */
  @Test
  void aDayOfTheListRunsFromMidnightToMidnightInIndia() {
    var day = java.time.LocalDate.of(2027, 4, 1);

    var filter = new AdminInvoices.Filter(null, day, day);

    assertThat(filter.since()).isEqualTo(Instant.parse("2027-03-31T18:30:00Z"));
    assertThat(filter.until()).isEqualTo(Instant.parse("2027-04-01T18:30:00Z"));
    var farAway = new AdminInvoices.Filter(null, java.time.LocalDate.MIN, java.time.LocalDate.MAX);
    assertThat(farAway.since()).isEqualTo(Instant.parse("1999-12-31T18:30:00Z"));
    assertThat(farAway.until()).isEqualTo(Instant.parse("9999-12-30T18:30:00Z"));
    assertThat(new AdminInvoices.Filter("1", null, null).since()).isNull();
    assertThat(new AdminInvoices.Filter("1", null, null).until()).isNull();
  }
}
