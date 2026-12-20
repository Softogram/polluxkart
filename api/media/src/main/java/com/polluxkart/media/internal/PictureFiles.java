package com.polluxkart.media.internal;

import com.polluxkart.shared.ServiceException;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Paints what an admin sent anew, in each of our sizes. So nothing else of the file reaches a shopper: not
 * where and when a phone took the photo, and no program that somebody hid in it.
 */
final class PictureFiles {

  /** The longer side in pixels: a small one for lists, a card of a product, and the whole display. */
  static final List<Integer> SIDES = List.of(320, 640, 1280);

  /** The longer side of what was sent. Below the first number, a product looks blurred on most displays. */
  static final int MIN_SIDE = 640;

  static final int MAX_SIDE = 2_000;

  /**
   * A JPEG may be painted in several passes, each a little sharper. Programs make about ten. Each pass costs
   * time for the whole picture, so a small file with thousands of them would keep the server busy for an hour.
   */
  static final int MAX_PASSES = 20;

  /** What every app has room for beside a link. Around a picture of another shape, the rest is white. */
  static final Size PREVIEW = new Size(1200, 630);

  /** WhatsApp shows no picture at all when its file is larger. */
  static final int MAX_PREVIEW_BYTES = 300_000;

  /** How close the file comes to the picture, from 0 to 1. Above this, nobody sees a difference. */
  private static final float QUALITY = 0.85f;

  /** @param longerSide which of our sizes it is */
  record File(int longerSide, byte[] jpeg) {}

  record Size(int width, int height) {

    /** As large as it may be for this longer side. A picture is never made larger than it came. */
    Size within(int longerSide) {
      return within(new Size(longerSide, longerSide));
    }

    /** The same for a place that is no square. */
    Size within(Size place) {
      float smaller =
          Math.min((float) place.width / width, (float) place.height / height);
      if (smaller >= 1) {
        return this;
      }
      return new Size(
          Math.max(1, Math.round(width * smaller)), Math.max(1, Math.round(height * smaller)));
    }
  }

  private final BufferedImage picture;

  private PictureFiles(BufferedImage picture) {
    this.picture = picture;
  }

  /** @throws ServiceException when it is no whole JPEG, or has a size that we do not take */
  static PictureFiles read(byte[] upload) {
    if (passesOf(upload) > MAX_PASSES) {
      throw new ServiceException(MediaErrorCode.PICTURE_UNREADABLE, "too many passes");
    }
    ImageReader reader = ImageIO.getImageReadersByFormatName("jpeg").next();
    var problems = new ArrayList<String>();
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
      reader.addIIOReadWarningListener((source, warning) -> problems.add(warning));
      reader.setInput(input, true, true);
      // Asked before it is painted, because a small file can claim to be a picture that fills the memory.
      int longer = Math.max(reader.getWidth(0), reader.getHeight(0));
      if (longer < MIN_SIDE || longer > MAX_SIDE) {
        throw new ServiceException(
            MediaErrorCode.PICTURE_WRONG_SIZE,
            reader.getWidth(0) + " by " + reader.getHeight(0) + " pixels");
      }
      BufferedImage picture = reader.read(0);
      if (!problems.isEmpty()) {
        // Such as a file that ends too early. The rest of the picture would be grey.
        throw new IOException(problems.getFirst());
      }
      return new PictureFiles(picture);
    } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
      throw new ServiceException(MediaErrorCode.PICTURE_UNREADABLE, "not a whole JPEG", e);
    } finally {
      reader.dispose();
    }
  }

  /** Each begins with the same two bytes, which a JPEG never has inside its picture. */
  private static int passesOf(byte[] jpeg) {
    int passes = 0;
    for (int at = 1; at < jpeg.length; at++) {
      if (jpeg[at - 1] == (byte) 0xFF && jpeg[at] == (byte) 0xDA) {
        passes++;
      }
    }
    return passes;
  }

  Size size() {
    return new Size(picture.getWidth(), picture.getHeight());
  }

  /** The smallest first. */
  List<File> inOurSizes() {
    return SIDES.stream()
        .map(side -> new File(side, jpeg(scaled(size().within(side)), QUALITY)))
        .toList();
  }

  /** Whole, in the middle, and on white. */
  byte[] preview() {
    BufferedImage whole = scaled(size().within(PREVIEW));
    var preview =
        new BufferedImage(PREVIEW.width(), PREVIEW.height(), BufferedImage.TYPE_INT_RGB);
    var painter = preview.createGraphics();
    try {
      painter.setColor(Color.WHITE);
      painter.fillRect(0, 0, PREVIEW.width(), PREVIEW.height());
      painter.drawImage(
          whole,
          (PREVIEW.width() - whole.getWidth()) / 2,
          (PREVIEW.height() - whole.getHeight()) / 2,
          null);
    } finally {
      painter.dispose();
    }
    // Only a picture full of tiny things, such as sand, needs more than one round.
    float quality = QUALITY;
    byte[] file = jpeg(preview, quality);
    while (file.length > MAX_PREVIEW_BYTES && quality > 0.2f) {
      quality -= 0.15f;
      file = jpeg(preview, quality);
    }
    return file;
  }

  /** In steps of at most one half, because a larger step would skip some of the pixels. */
  private BufferedImage scaled(Size target) {
    BufferedImage current = picture;
    while (current.getWidth() > 2 * target.width() && current.getHeight() > 2 * target.height()) {
      current = painted(current, new Size(current.getWidth() / 2, current.getHeight() / 2));
    }
    return painted(current, target);
  }

  private static BufferedImage painted(BufferedImage source, Size size) {
    var result = new BufferedImage(size.width(), size.height(), BufferedImage.TYPE_INT_RGB);
    var painter = result.createGraphics();
    try {
      painter.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      painter.drawImage(source, 0, 0, size.width(), size.height(), Color.WHITE, null);
      return result;
    } finally {
      painter.dispose();
    }
  }

  private static byte[] jpeg(BufferedImage picture, float quality) {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    var bytes = new ByteArrayOutputStream();
    try (var output = new MemoryCacheImageOutputStream(bytes)) {
      ImageWriteParam settings = writer.getDefaultWriteParam();
      settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      settings.setCompressionQuality(quality);
      // On a slow connection, the whole picture appears at once and then becomes sharp.
      settings.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
      writer.setOutput(output);
      writer.write(null, new IIOImage(picture, null, null), settings);
    } catch (IOException e) {
      throw new UncheckedIOException("writing to the memory cannot fail", e);
    } finally {
      writer.dispose();
    }
    return bytes.toByteArray();
  }
}
