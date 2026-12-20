package com.polluxkart.catalog.internal;

import java.math.BigDecimal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What is known about one product, such as "6.1" for the size of the display. Exactly one of the last three
 * is not null, as the kind of the field asks.
 */
public record SpecValue(
    UUID field, @Nullable String text, @Nullable BigDecimal number, @Nullable Boolean yesNo) {

  /** Such as "6.1", "true" or "AMOLED". */
  public String inWords() {
    if (number != null) {
      return number.stripTrailingZeros().toPlainString();
    }
    return text == null ? String.valueOf(yesNo) : text;
  }
}
