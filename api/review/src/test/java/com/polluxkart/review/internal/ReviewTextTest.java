package com.polluxkart.review.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a reviewer typed, and the sums of the page. The ids are those of docs/design/test/issue-160-verified-reviews.md. */
class ReviewTextTest {

  /** T1: a text keeps its paragraphs, and loses what nobody meant. */
  @Test
  void aTextKeepsItsParagraphsAndLosesWhatNobodyMeant() {
    String typed = "  First\t\tline \u0000 here.  \r\n\r\n\r\n\r\n  Second line.\rThird\u00a0line.\n\n";

    assertThat(ReviewText.paragraphs(typed)).isEqualTo("First line here.\n\nSecond line.\nThird line.");
    assertThat(ReviewText.paragraphs(" \n\t\r\n ")).isNull();
    assertThat(ReviewText.paragraphs(null)).isNull();
  }

  /** T2: a title or a name stays on one line. */
  @Test
  void aTitleOrANameStaysOnOneLine() {
    assertThat(ReviewText.line("  Very\ngood\r\nphone ")).isEqualTo("Very good phone");
    assertThat(ReviewText.line(" \t ")).isNull();
  }

  /** T3: what is not invisible stays exactly as typed, also what looks like HTML. */
  @Test
  void whatLooksLikeHtmlStaysAsTyped() {
    String typed = "<script>alert('x')</script> &amp; <b>bold</b> 👨‍👩‍👧 बहुत अच्छा";

    assertThat(ReviewText.paragraphs(typed)).isEqualTo(typed);
    assertThat(ReviewText.line(typed)).isEqualTo(typed);
  }

  /** T4: the average in whole tenths, rounded half up, with integers only. */
  @ParameterizedTest
  @CsvSource({"9, 2, 45", "14, 3, 47", "3, 2, 15", "13, 3, 43", "17, 4, 43", "5, 1, 50", "1, 1, 10", "11, 4, 28"})
  void theAverageIsInWholeTenthsRoundedHalfUp(long total, long count, int tenths) {
    assertThat(ReviewText.averageInTenths(total, count)).isEqualTo(tenths);
  }

  @Test
  void nothingHasNoAverage() {
    assertThatThrownBy(() -> ReviewText.averageInTenths(0, 0)).isInstanceOf(IllegalArgumentException.class);
  }
}
