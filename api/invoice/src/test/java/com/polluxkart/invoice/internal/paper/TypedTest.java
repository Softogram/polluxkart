package com.polluxkart.invoice.internal.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T1 to T6 of the test plan: names and addresses in every script that people in India write. */
class TypedTest {

  /** T1. */
  @ParameterizedTest
  @ValueSource(
      strings = {"Priya Sharma", "D'Souza & Söhne", "Flat 4B/12, 2nd floor (rear) #7", "₹ 5 <b>shop</b>", "Łódź Ünal Çelik"})
  void whatOurFontHasIsWrittenAsText(String typed) {
    Typed shown = Typed.of(typed, 8.5f, 240);

    assertThat(shown.text()).isEqualTo(typed);
    assertThat(shown.picture()).isNull();
  }

  /** T2: each of them has letters that change next to each other, and a digit and a comma of the address around it. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          Hindi     | प्रिया शर्मा, कृष्णा मार्ग 12
          Bengali   | প্রিয়া শর্মা, কৃষ্ণনগর 12
          Gujarati  | પ્રિયા શર્મા, અમદાવાદ 12
          Punjabi   | ਪ੍ਰਿਆ ਸ਼ਰਮਾ, ਅੰਮ੍ਰਿਤਸਰ 12
          Tamil     | பிரியா சர்மா, சென்னை 12
          Telugu    | ప్రియా శర్మ, హైదరాబాద్ 12
          Kannada   | ಪ್ರಿಯಾ ಶರ್ಮಾ, ಬೆಂಗಳೂರು 12
          Malayalam | പ്രിയ ശർമ്മ, തിരുവനന്തപുരം 12
          Odia      | ପ୍ରିୟା ଶର୍ମା, ଭୁବନେଶ୍ୱର 12
          Urdu      | پریا شرما، لکھنؤ 12
          """)
  void everyScriptOfIndiaIsDrawn(String language, String typed) throws IOException {
    Typed shown = Typed.of(typed, 8.5f, 240);

    assertThat(shown.text()).isEqualTo(typed);
    assertThat(shown.width()).isBetween(40f, 240f);
    assertThat(inkOf(pictureOf(shown))).as("dots of ink").isGreaterThan(1_000);
    assertThat(typed.codePoints().filter(letter -> Fonts.forDrawing().stream().noneMatch(font -> font.canDisplay(letter))))
        .as("letters that no font of ours has")
        .isEmpty();
  }

  /**
   * T3: the sign for a short i is typed after its consonant and stands before it. A drawing that only puts one letter
   * after another would give both words the same picture.
   */
  @Test
  void theLettersTakeTheirPlacesAndForms() throws IOException {
    BufferedImage joined = pictureOf(Typed.of("क्षि", 20, 240));
    BufferedImage apart = pictureOf(Typed.of("क ् ष ि", 20, 240));

    assertThat(joined.getWidth()).isLessThan(apart.getWidth() * 2 / 3);
  }

  /** T4. */
  @Test
  void aLongTextGoesOnInTheNextLine() throws IOException {
    Typed one = Typed.of("कृष्णा मार्ग", 8.5f, 240);
    Typed many = Typed.of("कृष्णा मार्ग ".repeat(8), 8.5f, 240);

    assertThat(many.width()).isLessThanOrEqualTo(240);
    assertThat(pictureOf(many).getHeight()).isGreaterThanOrEqualTo(2 * pictureOf(one).getHeight());
  }

  /** T5: XML has no way to write these, and one of them would stop the whole PDF. */
  @ParameterizedTest
  @ValueSource(strings = {"Priya\uFFFF Sharma", "\u0000Priya Sharma", "Priya \uD800Sharma", "Priya Sharma\uFFFE "})
  void whatXmlCannotHoldIsLeftOut(String typed) {
    assertThat(Typed.of(typed, 8.5f, 240)).isEqualTo(new Typed("Priya Sharma", null, 0));
  }

  /** T6: such as Chinese or a smiling face. The rest of the text stays readable around an empty box. */
  @Test
  void aLetterThatNoFontHasStopsNothing() throws IOException {
    Typed shown = Typed.of("Priya 中 😀 Sharma", 8.5f, 240);

    assertThat(inkOf(pictureOf(shown))).isGreaterThan(1_000);
  }

  @Test
  void itsTextIsNotForALog() {
    assertThat(Typed.of("Priya Sharma", 8.5f, 240)).hasToString("[typed]");
  }

  private static BufferedImage pictureOf(Typed shown) throws IOException {
    assertThat(shown.picture()).startsWith("data:image/png;base64,");
    byte[] file = Base64.getDecoder().decode(shown.picture().substring("data:image/png;base64,".length()));
    return ImageIO.read(new ByteArrayInputStream(file));
  }

  private static long inkOf(BufferedImage picture) {
    long ink = 0;
    for (int x = 0; x < picture.getWidth(); x++) {
      for (int y = 0; y < picture.getHeight(); y++) {
        ink += new Color(picture.getRGB(x, y)).getGreen() < 128 ? 1 : 0;
      }
    }
    return ink;
  }
}
