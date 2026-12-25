package com.polluxkart.invoice.internal.paper;

import com.polluxkart.shared.Money;
import java.util.Locale;

/** Writes an amount in words, as Indian invoices do, so that nobody can add a digit to the total. */
final class InWords {

  private static final String[] SMALL = {
    "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
  };
  private static final String[] TENS = {
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
  };

  private InWords() {}

  /** Such as "Rupees one lakh eighteen thousand and fifty paise only". An invoice always has a total above zero. */
  static String of(Money amount) {
    long rupees = amount.paise() / 100;
    long paise = amount.paise() % 100;
    String inPaise = words(paise) + (paise == 1 ? " paisa" : " paise");
    if (paise == 0) {
      return "Rupees " + words(rupees) + " only";
    }
    return rupees == 0
        ? inPaise.substring(0, 1).toUpperCase(Locale.ROOT) + inPaise.substring(1) + " only"
        : "Rupees " + words(rupees) + " and " + inPaise + " only";
  }

  /** Empty for 0. */
  private static String words(long number) {
    if (number < 20) {
      return SMALL[(int) number];
    }
    if (number < 100) {
      return join(TENS[(int) (number / 10)], number % 10);
    }
    if (number < 1_000) {
      return join(words(number / 100) + " hundred", number % 100);
    }
    if (number < 1_00_000) {
      return join(words(number / 1_000) + " thousand", number % 1_000);
    }
    if (number < 1_00_00_000) {
      return join(words(number / 1_00_000) + " lakh", number % 1_00_000);
    }
    return join(words(number / 1_00_00_000) + " crore", number % 1_00_00_000);
  }

  private static String join(String head, long rest) {
    return rest == 0 ? head : head + " " + words(rest);
  }
}
