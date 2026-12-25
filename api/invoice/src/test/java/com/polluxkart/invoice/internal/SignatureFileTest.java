package com.polluxkart.invoice.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.polluxkart.shared.ServiceException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SignatureFileTest {

  @Test
  void aSignatureIsPaintedAnewAndLooksTheSame() throws IOException {
    byte[] upload = file("jpeg", signature(600, 240));

    BufferedImage kept = ImageIO.read(new ByteArrayInputStream(SignatureFile.painted(upload)));

    assertThat(kept.getWidth()).isEqualTo(600);
    assertThat(kept.getHeight()).isEqualTo(240);
    // On the line of the pen, and beside it.
    assertThat(new Color(kept.getRGB(300, 120)).getRed()).isCloseTo(0, within(40));
    assertThat(new Color(kept.getRGB(300, 20)).getRed()).isCloseTo(255, within(15));
  }

  @Test
  void theSameUploadGivesTheSameFile() throws IOException {
    byte[] upload = file("jpeg", signature(500, 200));

    assertThat(SignatureFile.painted(upload)).isEqualTo(SignatureFile.painted(upload.clone()));
  }

  /** Such as where a phone took it, which stands in a comment of the file. */
  @Test
  void nothingElseOfTheFileIsKept() throws IOException {
    byte[] upload = file("jpeg", signature(300, 100));
    byte[] secret = "taken at 26.85 N 80.95 E <script>".getBytes(StandardCharsets.US_ASCII);
    var withComment = new ByteArrayOutputStream();
    withComment.write(upload, 0, 2);
    withComment.write(new byte[] {(byte) 0xFF, (byte) 0xFE, 0, (byte) (secret.length + 2)});
    withComment.write(secret);
    withComment.write(upload, 2, upload.length - 2);
    withComment.write(secret);

    byte[] kept = SignatureFile.painted(withComment.toByteArray());

    assertThat(new String(withComment.toByteArray(), StandardCharsets.ISO_8859_1)).contains("26.85 N");
    assertThat(new String(kept, StandardCharsets.ISO_8859_1)).doesNotContain("26.85 N", "script");
  }

  @ParameterizedTest
  @CsvSource({"200, 60", "600, 600", "80, 200", "600, 1"})
  void theEdgesOfTheSizeAreTaken(int width, int height) throws IOException {
    assertThat(SignatureFile.painted(file("jpeg", signature(width, height)))).isNotEmpty();
  }

  @ParameterizedTest
  @CsvSource({"199, 100", "601, 100", "100, 601", "4000, 3000"})
  void aPictureOfAnotherSizeIsRefused(int width, int height) throws IOException {
    byte[] upload = file("jpeg", signature(width, height));

    assertRefused(upload, InvoiceErrorCode.SIGNATURE_WRONG_SIZE);
  }

  @Test
  void whatIsNoWholeJpegIsRefused() throws IOException {
    byte[] whole = file("jpeg", signature(400, 200));

    assertRefused(new byte[0], InvoiceErrorCode.SIGNATURE_UNREADABLE);
    assertRefused("<svg onload='alert(1)'/>".getBytes(StandardCharsets.UTF_8), InvoiceErrorCode.SIGNATURE_UNREADABLE);
    assertRefused(file("png", signature(400, 200)), InvoiceErrorCode.SIGNATURE_UNREADABLE);
    assertRefused(Arrays.copyOf(whole, whole.length / 2), InvoiceErrorCode.SIGNATURE_UNREADABLE);
  }

  /** Each pass costs time for the whole picture, so a file that asks for many is refused before it is opened. */
  @Test
  void aFileWithManyPassesIsRefused() throws IOException {
    byte[] whole = file("jpeg", signature(400, 200));
    var many = new ByteArrayOutputStream();
    many.write(whole);
    for (int pass = 0; pass < SignatureFile.MAX_PASSES; pass++) {
      many.write(new byte[] {(byte) 0xFF, (byte) 0xDA});
    }

    assertRefused(many.toByteArray(), InvoiceErrorCode.SIGNATURE_UNREADABLE);
  }

  /** The database takes at most 512 KB, and no picture of the largest size needs as much. */
  @Test
  void evenAPictureFullOfNoiseFitsTheDatabase() throws IOException {
    var noise = new BufferedImage(600, 600, BufferedImage.TYPE_INT_RGB);
    var random = new Random(154);
    for (int x = 0; x < 600; x++) {
      for (int y = 0; y < 600; y++) {
        noise.setRGB(x, y, random.nextInt());
      }
    }

    assertThat(SignatureFile.painted(file("jpeg", noise)).length).isLessThan(512 * 1024);
  }

  private static void assertRefused(byte[] upload, InvoiceErrorCode code) {
    assertThatThrownBy(() -> SignatureFile.painted(upload))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code));
  }

  /** A line of ink across white paper. */
  private static BufferedImage signature(int width, int height) {
    var picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    var pen = picture.createGraphics();
    pen.setColor(Color.WHITE);
    pen.fillRect(0, 0, width, height);
    pen.setColor(Color.BLACK);
    pen.setStroke(new BasicStroke(12));
    pen.drawLine(0, height / 2, width, height / 2);
    pen.dispose();
    return picture;
  }

  private static byte[] file(String format, BufferedImage picture) throws IOException {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(picture, format, bytes);
    return bytes.toByteArray();
  }
}
