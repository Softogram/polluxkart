package com.polluxkart.inventory.api;

import java.util.regex.Pattern;

/**
 * The postal code of an address in India: six digits, and the first is never 0. Kept as text, so that no
 * digit is ever lost.
 */
public record Pincode(String digits) {

  /** The same rule as the database's and the website's. */
  public static final String PATTERN = "[1-9][0-9]{5}";

  private static final Pattern SIX_DIGITS = Pattern.compile(PATTERN);

  public Pincode {
    if (digits == null || !SIX_DIGITS.matcher(digits).matches()) {
      throw new IllegalArgumentException("a pincode has six digits and does not begin with 0");
    }
  }

  @Override
  public String toString() {
    return digits;
  }
}
