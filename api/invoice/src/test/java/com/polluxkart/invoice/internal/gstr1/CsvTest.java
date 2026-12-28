package com.polluxkart.invoice.internal.gstr1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.IndianState;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What may stand in a file that a spreadsheet opens (#158). The ids are those of the test plan. */
class CsvTest {

  /** V1: rows end as RFC 4180 and Windows want it. */
  @Test
  void aTableIsPlainText() {
    var table = new Csv("Number", "Value", "Rate").row("PK/26-27/000123", "-0.05", "").row("CN/26-27/000001", "7", "18.00");

    assertThat(table).hasToString("Number,Value,Rate\r\nPK/26-27/000123,-0.05,\r\nCN/26-27/000001,7,18.00\r\n");
  }

  /** V2: a formula, a second column, a second row, and letters that a spreadsheet may guess wrongly. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "=1+1", "+91", "@SUM(A1)", "-A1", "-1+1", "-", " =1", "\t=1", "a,b", "a\"b", "a\nb", "a\rb", "'a", "a;b", "a=b",
        "₹5", " "
      })
  void aCellThatIsNoNumberAndNoPlainWordIsRefused(String cell) {
    var table = new Csv("Number");

    assertThatThrownBy(() -> table.row(cell))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining(cell.isBlank() ? "\n" : cell);
    assertThat(table).as("nothing of it was written").hasToString("Number\r\n");
  }

  /** V3 */
  @Test
  void aRowHasACellForEachHeading() {
    assertThatThrownBy(() -> new Csv("Number", "Value").row("1")).isInstanceOf(IllegalArgumentException.class);
  }

  /** V4: whole paise in, never rounded, also below zero and at the largest amount. */
  @ParameterizedTest
  @CsvSource({
    "0, 0.00", "5, 0.05", "-5, -0.05", "100, 1.00", "11800000, 118000.00", "-846610, -8466.10",
    "9223372036854775807, 92233720368547758.07"
  })
  void anAmountIsRupeesWithTwoDigits(long paise, String text) {
    assertThat(Csv.rupees(paise)).isEqualTo(text);
  }

  /** V5 */
  @ParameterizedTest
  @CsvSource({"0, 0.00", "25, 0.25", "500, 5.00", "1800, 18.00", "4000, 40.00"})
  void aRateIsPercentWithTwoDigits(int bps, String text) {
    assertThat(Csv.percent(bps)).isEqualTo(text);
  }

  /** V6: the day in India, with the short English month that the offline tool knows, so "Sep" and not "Sept". */
  @ParameterizedTest
  @CsvSource({
    "2026-12-31T18:29:59.999Z, 31-Dec-2026", "2026-12-31T18:30:00Z, 01-Jan-2027", "2026-09-04T06:30:00Z, 04-Sep-2026"
  })
  void aDayIsTheOneInIndia(Instant moment, String text) {
    assertThat(Csv.day(moment)).isEqualTo(text);
  }

  /** V7: every state can stand in a file. */
  @ParameterizedTest
  @EnumSource(IndianState.class)
  void everyStateIsPlainWords(IndianState state) {
    String cell = state.gstCode() + "-" + state.inWords();

    assertThat(new Csv("State").row(cell)).hasToString("State\r\n" + cell + "\r\n");
  }
}
