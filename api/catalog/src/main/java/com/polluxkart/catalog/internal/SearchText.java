package com.polluxkart.catalog.internal;

import java.text.Normalizer;
import java.text.Normalizer.Form;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What somebody typed into the search, in the form in which the database keeps every name: "WH-1000XM5" is
 * "wh 1000 xm 5". Only small letters, digits and spaces are left, so nothing in it can mean something to
 * the database.
 *
 * @param joined everything without spaces, such as "sma566b" for "SM-A566B"
 */
public record SearchText(List<Word> words, String joined) {

  /**
   * A product must have every word.
   *
   * @param patterns for LIKE. One of them is enough
   */
  public record Word(String text, List<String> patterns) {}

  private static final Pattern SPACE = Pattern.compile("[\\s,;]+");
  private static final Pattern PART = Pattern.compile("[a-z]+|[0-9]+");

  /** They say nothing about a product: "case for iphone". */
  static final Set<String> SMALL_WORDS =
      Set.of("a", "an", "and", "for", "in", "of", "the", "to", "with");

  public static SearchText of(String typed) {
    List<String> all =
        SPACE
            .splitAsStream(plain(typed))
            .map(SearchText::inParts)
            .filter(word -> !word.isEmpty())
            .toList();
    List<String> telling = all.stream().filter(word -> !SMALL_WORDS.contains(word)).toList();
    List<String> words = (telling.isEmpty() ? all : telling).stream().distinct().toList();
    return new SearchText(
        IntStream.range(0, words.size()).mapToObj(place -> wordAt(place, words)).toList(),
        joined(all));
  }

  /** Also "power bank" for a Powerbank, and "powerbank" for a Power Bank. */
  private static Word wordAt(int place, List<String> words) {
    String word = words.get(place);
    var patterns = new LinkedHashSet<String>();
    patterns.add("% " + word + "%");
    patterns.add("% " + inOtherNumber(word) + " %");
    patterns.add("% " + joined(List.of(word)) + "%");
    if (place > 0) {
      patterns.add("% " + joined(words.subList(place - 1, place + 1)) + "%");
    }
    if (place < words.size() - 1) {
      patterns.add("% " + joined(words.subList(place, place + 2)) + "%");
    }
    return new Word(word, List.copyOf(patterns));
  }

  /** "cable" for "cables", and "batteries" for "battery". The same word where its beginning is enough. */
  static String inOtherNumber(String word) {
    if (word.matches("[a-z]{2,}[^aeiou]ies")) {
      return word.replaceFirst("ies$", "y");
    }
    if (word.matches("[a-z]{2,}[^aeiou ]y")) {
      return word.replaceFirst("y$", "ies");
    }
    if (word.matches("[a-z]+(ch|sh|ss|x)es")) {
      return word.replaceFirst("es$", "");
    }
    return word.matches("[a-z]{2,}[^s ]s") ? word.replaceFirst("s$", "") : word;
  }

  /** In small letters and without accents. */
  static String plain(String typed) {
    return Normalizer.normalize(typed.toLowerCase(Locale.ROOT), Form.NFKD)
        .replaceAll("[\\u0300-\\u036f]", "");
  }

  private static String inParts(String word) {
    return PART.matcher(word).results().map(MatchResult::group).collect(Collectors.joining(" "));
  }

  private static String joined(List<String> words) {
    return String.join("", words).replace(" ", "");
  }
}
