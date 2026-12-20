package com.polluxkart.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.catalog.internal.SearchText.Word;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SearchTextTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "Galaxy A56              | galaxy, a 56       | galaxya56",
        "WH-1000XM5              | wh 1000 xm 5       | wh1000xm5",
        "'  usb-c ;  cable, 2m ' | usb c, cable, 2 m  | usbccable2m",
        "case for the iPhone     | case, iphone       | casefortheiphone",
        "Café                    | cafe               | cafe",
        "cable CABLE             | cable              | cablecable",
        // Somebody who types only small words means them.
        "The One                 | one                | theone",
        "the a                   | the, a             | thea",
        "%_( मोबाइल              | ''                 | ''",
      })
  void whatWasTypedIsCutIntoWords(String typed, String words, String joined) {
    SearchText text = SearchText.of(typed);

    assertThat(text.words().stream().map(Word::text).collect(Collectors.joining(", ")))
        .isEqualTo(words);
    assertThat(text.joined()).isEqualTo(joined);
  }

  @Test
  void aWordMayBeWrittenInSeveralWays() {
    List<Word> words = SearchText.of("power banks 20w").words();

    assertThat(words.get(0).patterns())
        .containsExactlyInAnyOrder("% power%", "% power %", "% powerbanks%");
    assertThat(words.get(1).patterns())
        .containsExactlyInAnyOrder("% banks%", "% bank %", "% powerbanks%", "% banks20w%");
    assertThat(words.get(2).patterns())
        .containsExactlyInAnyOrder("% 20 w%", "% 20 w %", "% 20w%", "% banks20w%");
  }

  @ParameterizedTest
  @CsvSource({
    "cables, cable",
    "cable, cable",
    "batteries, battery",
    "battery, batteries",
    "watches, watch",
    "boxes, box",
    "cases, case",
    "bags, bag",
    "series, sery", // No English, and it does no harm: "series" itself is looked for too.
    "wireless, wireless",
    "gps, gps",
    "key, key",
    "tv, tv",
    "a 56, a 56",
  })
  void aWordForOneIsAlsoFoundForMany(String word, String other) {
    assertThat(SearchText.inOtherNumber(word)).isEqualTo(other);
  }
}
