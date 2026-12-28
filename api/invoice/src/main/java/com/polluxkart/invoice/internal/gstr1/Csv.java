package com.polluxkart.invoice.internal.gstr1;

import com.polluxkart.invoice.internal.FinancialYear;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A table as plain text, which every spreadsheet opens. It takes numbers and plain words only and refuses the rest, so
 * nothing in it needs quotes, and no spreadsheet runs a cell as a formula, which {@code =}, {@code +}, {@code -} or
 * {@code @} at its beginning would do.
 */
final class Csv {

  /** An empty cell. */
  static final String NOTHING = "";

  private static final Pattern HARMLESS =
      Pattern.compile("|-?[0-9]+(\\.[0-9]{2})?|[A-Za-z0-9][A-Za-z0-9 ./%()&-]*");

  /** As the government's offline tool writes a day, such as 28-Dec-2026. */
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH).withZone(FinancialYear.INDIA);

  private final StringBuilder text = new StringBuilder();
  private final int columns;

  Csv(String... headings) {
    this.columns = headings.length;
    row(headings);
  }

  Csv row(String... cells) {
    if (cells.length != columns) {
      throw new IllegalArgumentException("a row of " + cells.length + " cells in a table with " + columns);
    }
    for (String cell : cells) {
      if (!HARMLESS.matcher(cell).matches()) {
        // Without the cell, because nobody knows what stands in it.
        throw new IllegalArgumentException("a cell that is neither a number nor plain words");
      }
    }
    text.append(String.join(",", cells)).append("\r\n");
    return this;
  }

  /** Rupees with two digits after the point and no commas, such as 118000.00 or -0.05. */
  static String rupees(long paise) {
    return BigDecimal.valueOf(paise, 2).toPlainString();
  }

  /** A GST rate in percent, such as 18.00. */
  static String percent(int bps) {
    return BigDecimal.valueOf(bps, 2).toPlainString();
  }

  /** The day of this moment in India. */
  static String day(Instant moment) {
    return DAY.format(moment);
  }

  @Override
  public String toString() {
    return text.toString();
  }
}
