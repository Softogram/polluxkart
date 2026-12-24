package com.polluxkart.invoice.internal;

import com.polluxkart.shared.ServiceException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Paints the picture of a signature anew, so that nothing else of the file is kept: not where a phone took it, and
 * nothing that somebody hid in it and that every invoice would then carry. Media does the same with the pictures of
 * products, and invoice may not call media.
 */
final class SignatureFile {

  /** The longer side in pixels. With fewer, the strokes look torn on paper. */
  static final int MIN_SIDE = 200;

  /** Printed 5 cm wide, 600 pixels are as fine as a printer prints. */
  static final int MAX_SIDE = 600;

  /** A JPEG may be painted in several passes. Programs make about ten, and thousands would keep the server busy. */
  static final int MAX_PASSES = 20;

  /** How close the file comes to the picture, from 0 to 1. */
  private static final float QUALITY = 0.9f;

  private SignatureFile() {}

  /**
   * The same picture in a file of our own. The same upload gives the same file.
   *
   * @throws ServiceException when it is no whole JPEG, or has a size that we do not take
   */
  static byte[] painted(byte[] upload) {
    if (passesOf(upload) > MAX_PASSES) {
      throw new ServiceException(InvoiceErrorCode.SIGNATURE_UNREADABLE, "too many passes");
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
            InvoiceErrorCode.SIGNATURE_WRONG_SIZE, reader.getWidth(0) + " by " + reader.getHeight(0) + " pixels");
      }
      BufferedImage picture = reader.read(0);
      if (!problems.isEmpty()) {
        // Such as a file that ends too early. The rest of the signature would be missing.
        throw new IOException(problems.getFirst());
      }
      return jpeg(picture);
    } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
      throw new ServiceException(InvoiceErrorCode.SIGNATURE_UNREADABLE, "not a whole JPEG", e);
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

  private static byte[] jpeg(BufferedImage picture) {
    var ours = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_RGB);
    var painter = ours.createGraphics();
    try {
      painter.drawImage(picture, 0, 0, Color.WHITE, null);
    } finally {
      painter.dispose();
    }
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    var bytes = new ByteArrayOutputStream();
    try (var output = new MemoryCacheImageOutputStream(bytes)) {
      ImageWriteParam settings = writer.getDefaultWriteParam();
      settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      settings.setCompressionQuality(QUALITY);
      writer.setOutput(output);
      writer.write(null, new IIOImage(ours, null, null), settings);
    } catch (IOException e) {
      throw new UncheckedIOException("writing to the memory cannot fail", e);
    } finally {
      writer.dispose();
    }
    return bytes.toByteArray();
  }
}
