package com.polluxkart.review.internal;

import com.polluxkart.shared.Tidy;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** What a reviewer typed, without what they did not mean, and the sums that the page shows. */
public final class ReviewText {

  private ReviewText() {}

  /** A title or a name: one line, as every field of the shop's forms. Null when nothing is left. */
  public static @Nullable String line(@Nullable String typed) {
    return Tidy.text(typed);
  }

  /**
   * A text keeps its line breaks, and at most one empty line follows another. Each line loses its control signs, runs
   * of spaces and spaces at its ends. Nothing else changes: the page shows it as letters. Null when nothing is left.
   */
  public static @Nullable String paragraphs(@Nullable String typed) {
    if (typed == null) {
      return null;
    }
    String lines =
        Arrays.stream(typed.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1))
            .map(line -> line.replaceAll("[\\s\\p{Z}\\p{Cc}&&[^\\n]]+", " ").strip())
            .collect(Collectors.joining("\n"));
    String tidy = lines.replaceAll("\n{3,}", "\n\n").strip();
    return tidy.isEmpty() ? null : tidy;
  }

  /**
   * The average of the stars in whole tenths, rounded half up: 43 is 4.3. Only integers, so no machine rounds it
   * another way.
   *
   * @param count at least 1
   */
  public static int averageInTenths(long total, long count) {
    if (count < 1) {
      throw new IllegalArgumentException("an average of nothing is no number");
    }
    return Math.toIntExact((20 * total + count) / (2 * count));
  }
}
