package com.polluxkart;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.ThreadLocalRandom;
import javax.imageio.ImageIO;

/** Pictures that an admin could have taken. */
public final class Photo {

  private Photo() {}

  /** No two are alike, because a picture that we have already is not stored again. */
  public static byte[] jpeg(int width, int height) {
    return file("jpeg", width, height, ThreadLocalRandom.current().nextInt());
  }

  /** @param colour the same one gives the same file */
  public static byte[] file(String format, int width, int height, int colour) {
    var picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    var painter = picture.createGraphics();
    // In stripes, because one colour alone would be rounded to that of another picture.
    for (int stripe = 0; stripe < 4; stripe++) {
      painter.setColor(new Color(Integer.rotateLeft(colour, 8 * stripe)));
      painter.fillRect(stripe * width / 4, 0, width, height);
    }
    painter.dispose();
    var bytes = new ByteArrayOutputStream();
    try {
      ImageIO.write(picture, format, bytes);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return bytes.toByteArray();
  }
}
