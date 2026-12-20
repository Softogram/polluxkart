package com.polluxkart.catalog.internal;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Finds what somebody meant who typed "samsnug". */
final class Spelling {

  /** Numbers stay as they are: a Galaxy A57 is no misspelled A56. */
  private static final Pattern WORD = Pattern.compile("[A-Za-z]{4,}");

  private Spelling() {}

  /**
   * The same text, with the nearest known word in place of each one that the shop does not know.
   *
   * @param known words in small letters, and how often the shop has each
   */
  static String correct(String typed, Map<String, Long> known) {
    return WORD.matcher(typed).replaceAll(word -> nearest(word.group(), known));
  }

  private static String nearest(String typed, Map<String, Long> known) {
    String word = typed.toLowerCase(Locale.ROOT);
    if (SearchText.SMALL_WORDS.contains(word)
        || known.containsKey(SearchText.inOtherNumber(word))
        || known.keySet().stream().anyMatch(one -> one.startsWith(word))) {
      return typed;
    }
    int allowed = word.length() < 8 ? 1 : 2;
    record Candidate(String word, int mistakes, long times) {}
    return known.entrySet().stream()
        .filter(one -> Math.abs(one.getKey().length() - word.length()) <= allowed)
        .map(one -> new Candidate(one.getKey(), mistakes(word, one.getKey()), one.getValue()))
        .filter(one -> one.mistakes() <= allowed)
        .min(
            Comparator.comparingInt(Candidate::mistakes)
                .thenComparing(Comparator.comparingLong(Candidate::times).reversed())
                .thenComparing(Candidate::word))
        .map(Candidate::word)
        .orElse(typed);
  }

  /**
   * How many letters are wrong, missing, too many, or have changed places with their neighbour. Each cell
   * of the table is the answer for the first letters of both words.
   */
  static int mistakes(String typed, String meant) {
    int[][] table = new int[typed.length() + 1][meant.length() + 1];
    for (int i = 0; i <= typed.length(); i++) {
      for (int j = 0; j <= meant.length(); j++) {
        if (i == 0 || j == 0) {
          table[i][j] = i + j;
          continue;
        }
        boolean same = typed.charAt(i - 1) == meant.charAt(j - 1);
        int fewest = table[i - 1][j - 1] + (same ? 0 : 1);
        fewest = Math.min(fewest, Math.min(table[i - 1][j], table[i][j - 1]) + 1);
        boolean swapped =
            i > 1
                && j > 1
                && typed.charAt(i - 1) == meant.charAt(j - 2)
                && typed.charAt(i - 2) == meant.charAt(j - 1);
        table[i][j] = swapped ? Math.min(fewest, table[i - 2][j - 2] + 1) : fewest;
      }
    }
    return table[typed.length()][meant.length()];
  }
}
