package com.polluxkart.invoice.internal.paper;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.stream.Stream;

/**
 * The fonts that the PDFs are written with. They travel with the program, because a server has none of its own, and
 * each PDF carries the letters that it uses. Without that, a reader without the font shows no rupee sign.
 */
final class Fonts {

  static final String TEXT = "Inter-Regular";
  static final String STRONG = "Inter-SemiBold";
  static final String NAME = "SpaceGrotesk-Bold";

  /** What people in India write their names and addresses in, next to the Latin letters. */
  private static final List<String> SCRIPTS =
      List.of(
          "NotoSansDevanagari-Regular",
          "NotoSansBengali-Regular",
          "NotoSansGujarati-Regular",
          "NotoSansGurmukhi-Regular",
          "NotoSansTamil-Regular",
          "NotoSansTelugu-Regular",
          "NotoSansKannada-Regular",
          "NotoSansMalayalam-Regular",
          "NotoSansOriya-Regular",
          "NotoNaskhArabic-Regular");

  private Fonts() {}

  static InputStream file(String font) {
    InputStream file = Fonts.class.getResourceAsStream("/invoice/fonts/" + font + ".ttf");
    if (file == null) {
      throw new IllegalStateException("the program lacks its font " + font);
    }
    return file;
  }

  /** Read once, when the first invoice needs them. */
  static List<Font> forDrawing() {
    return Drawing.ALL;
  }

  private static final class Drawing {
    /** The font of the text comes first, so it draws every letter that it has. */
    static final List<Font> ALL =
        Stream.concat(Stream.of(TEXT), SCRIPTS.stream()).map(Drawing::read).toList();

    private static Font read(String font) {
      try (InputStream file = file(font)) {
        return Font.createFont(Font.TRUETYPE_FONT, file);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      } catch (FontFormatException e) {
        throw new IllegalStateException("cannot read the font " + font, e);
      }
    }
  }
}
