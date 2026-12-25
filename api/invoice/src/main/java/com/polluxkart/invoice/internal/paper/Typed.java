package com.polluxkart.invoice.internal.paper;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * Something that a person typed, such as the name of a shopper, ready for the PDF.
 *
 * <p>The library that writes the PDF puts one letter after another. In Hindi, Tamil and the other scripts of India the
 * letters change their form and their order next to each other, so a name would be misspelled. Java's own drawing knows
 * these rules. So a text with a letter that our font lacks is drawn by Java and stands in the PDF as a picture, with
 * the text itself for whoever has the PDF read aloud.
 *
 * @param picture its address, which holds the whole picture. Null for a text that the PDF can write itself
 * @param width of the picture, in points
 */
public record Typed(String text, @Nullable String picture, float width) {

  /** 432 dots for an inch, so that it is sharp on paper too. */
  private static final int DOTS_IN_A_POINT = 6;

  /** The colour of the text around it, {@code --foreground} of the theme. */
  private static final Color INK = new Color(0x1f292e);

  /** What XML has no way to write. One of them in a name would stop the whole PDF. */
  private static final String NOT_IN_XML = "[^\\t\\n\\r\\x{20}-\\x{D7FF}\\x{E000}-\\x{FFFD}\\x{10000}-\\x{10FFFF}]";

  /**
   * @param size of the letters, in points
   * @param widest where a line ends, in points. A longer text goes on in the next line
   */
  static Typed of(String typed, float size, float widest) {
    String text = typed.replaceAll(NOT_IN_XML, "").strip();
    if (text.isEmpty() || Fonts.forDrawing().getFirst().canDisplayUpTo(text) < 0) {
      return new Typed(text, null, 0);
    }
    BufferedImage drawn = draw(text, size, widest);
    return new Typed(text, inside("png", drawn), (float) drawn.getWidth() / DOTS_IN_A_POINT);
  }

  private static BufferedImage draw(String text, float size, float widest) {
    List<TextLayout> lines = lines(text, size * DOTS_IN_A_POINT, widest * DOTS_IN_A_POINT);
    double width = 1;
    double height = 0;
    for (TextLayout line : lines) {
      width = Math.max(width, Math.max(line.getAdvance(), line.getBounds().getMaxX()));
      height += line.getAscent() + line.getDescent();
    }
    var picture =
        new BufferedImage((int) Math.ceil(width), (int) Math.ceil(height), BufferedImage.TYPE_INT_RGB);
    Graphics2D pen = pen(picture);
    pen.setColor(Color.WHITE);
    pen.fillRect(0, 0, picture.getWidth(), picture.getHeight());
    pen.setColor(INK);
    float y = 0;
    for (TextLayout line : lines) {
      y += line.getAscent();
      line.draw(pen, 0, y);
      y += line.getDescent();
    }
    pen.dispose();
    return picture;
  }

  private static List<TextLayout> lines(String text, float size, float widest) {
    var letters = new AttributedString(text);
    Font font = Fonts.forDrawing().getFirst();
    for (int at = 0, next; at < text.length(); at = next) {
      int letter = text.codePointAt(at);
      next = at + Character.charCount(letter);
      font = fontFor(letter, font);
      letters.addAttribute(TextAttribute.FONT, font.deriveFont(size), at, next);
    }
    Graphics2D pen = pen(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
    var measurer = new LineBreakMeasurer(letters.getIterator(), pen.getFontRenderContext());
    var lines = new ArrayList<TextLayout>();
    while (measurer.getPosition() < text.length()) {
      lines.add(measurer.nextLayout(widest));
    }
    pen.dispose();
    return lines;
  }

  /** The font of the letter before, if it has this one too: a word stays in one font, or its letters do not join. */
  private static Font fontFor(int letter, Font before) {
    if (before.canDisplay(letter)) {
      return before;
    }
    // A letter that none of them has is drawn as an empty box.
    return Fonts.forDrawing().stream().filter(font -> font.canDisplay(letter)).findFirst().orElse(before);
  }

  private static Graphics2D pen(BufferedImage picture) {
    Graphics2D pen = picture.createGraphics();
    pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    pen.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    return pen;
  }

  private static String inside(String format, BufferedImage picture) {
    var file = new ByteArrayOutputStream();
    try {
      ImageIO.write(picture, format, file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return inside("image/" + format, file.toByteArray());
  }

  /** The picture as an address that holds all of it, so nothing is ever fetched for a PDF. */
  static String inside(String type, byte[] picture) {
    return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(picture);
  }

  @Override
  public String toString() {
    return "[typed]";
  }
}
