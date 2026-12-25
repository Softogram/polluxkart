package com.polluxkart.invoice.internal;

import com.polluxkart.shared.IndianState;

/**
 * A GSTIN, the 15 letters and digits under which the tax office knows a business: two digits for the state, the ten of
 * its PAN (the number of its income tax), one for how many registrations it has there, a Z, and a check character that
 * is worked out from the 14 before it.
 */
public final class Gstin {

  /** Of a business that pays GST in the usual way, in capitals. */
  public static final String FORM = "[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]";

  /** What a letter or digit counts is its place in here. */
  private static final String SIGNS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

  private Gstin() {}

  /**
   * Whether the last character fits the others, so that one wrong key, or two that changed places, is noticed.
   *
   * @param gstin of {@link #FORM}
   */
  static boolean hasRightCheckCharacter(String gstin) {
    int last = gstin.length() - 1;
    return gstin.charAt(last) == checkCharacterOf(gstin.substring(0, last));
  }

  /** @param gstin of {@link #FORM} */
  static boolean isOf(IndianState state, String gstin) {
    return gstin.startsWith(state.gstCode());
  }

  /** Every second sign counts twice, and what is then above 35 counts as its two digits to the base of 36. */
  static char checkCharacterOf(String first14) {
    int sum = 0;
    for (int at = 0; at < first14.length(); at++) {
      int counted = SIGNS.indexOf(first14.charAt(at)) * (at % 2 == 0 ? 1 : 2);
      sum += counted / SIGNS.length() + counted % SIGNS.length();
    }
    return SIGNS.charAt((SIGNS.length() - sum % SIGNS.length()) % SIGNS.length());
  }
}
