package com.polluxkart.invoice.internal.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Money;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** W1 of the test plan: the total in words, as Indian invoices write it. */
class InWordsTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          1             | One paisa only
          50            | Fifty paise only
          100           | Rupees one only
          1900          | Rupees nineteen only
          2000          | Rupees twenty only
          9999          | Rupees ninety nine and ninety nine paise only
          10000         | Rupees one hundred only
          10101         | Rupees one hundred one and one paisa only
          99900         | Rupees nine hundred ninety nine only
          100000        | Rupees one thousand only
          9999900       | Rupees ninety nine thousand nine hundred ninety nine only
          10000000      | Rupees one lakh only
          11800000      | Rupees one lakh eighteen thousand only
          99999999      | Rupees nine lakh ninety nine thousand nine hundred ninety nine and ninety nine paise only
          1000000000    | Rupees one crore only
          2407200005    | Rupees two crore forty lakh seventy two thousand and five paise only
          1234567890123 | Rupees one thousand two hundred thirty four crore fifty six lakh seventy eight thousand nine hundred one and twenty three paise only
          """)
  void writesTheAmountInWords(long paise, String words) {
    assertThat(InWords.of(new Money(paise))).isEqualTo(words);
  }
}
