package com.polluxkart.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SpellingTest {

  private static final Map<String, Long> KNOWN =
      Map.of(
          "samsung", 40L, "galaxy", 30L, "cable", 5L, "cables", 20L, "table", 5L, "headphones", 3L,
          "watch", 2L, "battery", 1L, "width", 1L);

  @ParameterizedTest
  @CsvSource({
    "samsnug, samsung",
    "Samsug A57, samsung A57",
    "galaxxy, galaxy",
    "galaxi, galaxy",
    "hedphone, headphones",
    "samsng galxy s25, samsung galaxy s25",
    // Both are one letter away, and the shop has more cables.
    "cablee, cables",
  })
  void aWordThatNobodyKnowsBecomesTheNearest(String typed, String meant) {
    assertThat(Spelling.correct(typed, KNOWN)).isEqualTo(meant);
  }

  @ParameterizedTest
  @CsvSource({
    "Samsung",
    "cabl", // The beginning of a word is enough.
    "tables", // Is the same word as "table", and nobody means "cables".
    "batteries",
    "with", // Nobody means "width".
    "sumsong", // Two mistakes in a short word could mean anything.
    "a57",
    "gxy",
  })
  void otherWordsStay(String typed) {
    assertThat(Spelling.correct(typed, KNOWN)).isEqualTo(typed);
  }

  /** Otherwise the same search would find something else after a restart. */
  @Test
  void theAlphabetDecidesBetweenEquals() {
    var known = new LinkedHashMap<String, Long>();
    for (String word : List.of("table", "cable", "fable")) {
      known.put(word, 5L);
    }

    assertThat(Spelling.correct("vable", known)).isEqualTo("cable");
  }

  @ParameterizedTest
  @CsvSource({
    "cable, cable, 0",
    "cable, table, 1",
    "cable, cabel, 1",
    "cable, cables, 1",
    "cable, able, 1",
    "cable, '', 5",
    "samsnug, samsung, 1",
    "kitten, sitting, 3",
  })
  void mistakesAreCounted(String typed, String meant, int mistakes) {
    assertThat(Spelling.mistakes(typed, meant)).isEqualTo(mistakes);
    assertThat(Spelling.mistakes(meant, typed)).isEqualTo(mistakes);
  }
}
