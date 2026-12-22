package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** An email writes amounts, days and phones as the website does, so a shopper reads the same in both. */
class FormatsTest {

  private final Formats format = new Formats("https://shop.test");

  /** The same table stands in web/src/lib/format.test.ts, for formatPaise. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "0; ₹0",
        "1; ₹0.01",
        "99; ₹0.99",
        "100; ₹1",
        "99900; ₹999",
        "100000; ₹1,000",
        "2999900; ₹29,999",
        "12999950; ₹1,29,999.50",
        "10000000; ₹1,00,000",
        "1000000000; ₹1,00,00,000",
        "99999999999; ₹99,99,99,999.99"
      })
  void anAmountIsWrittenWithLakhsAndCrores(long paise, String written) {
    assertThat(format.money(new Money(paise))).isEqualTo(written);
  }

  @ParameterizedTest
  @CsvSource({"1, 1, 1 day", "3, 3, 3 days", "2, 4, 2 to 4 days", "1, 2, 1 to 2 days"})
  void daysAreWrittenAsTheCheckoutPromisesThem(int fewest, int most, String written) {
    assertThat(format.days(fewest, most)).isEqualTo(written);
  }

  @ParameterizedTest
  @CsvSource({"1, 1 item", "2, 2 items", "3, 3 items"})
  void itemsAreCounted(int units, String written) {
    assertThat(format.items(units)).isEqualTo(written);
  }

  @Test
  void aPhoneIsWrittenInTwoParts() {
    assertThat(format.phone("9876543210")).isEqualTo("98765 43210");
  }
}
