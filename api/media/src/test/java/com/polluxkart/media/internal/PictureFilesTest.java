package com.polluxkart.media.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import com.polluxkart.shared.ServiceException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class PictureFilesTest {

  @ParameterizedTest
  @CsvSource({
    "2000, 1000, 320x160 640x320 1280x640",
    "1000, 2000, 160x320 320x640 640x1280",
    "640, 640, 320x320 640x640 640x640",
    "2000, 2, 320x1 640x1 1280x1",
  })
  void isPaintedInEachSizeAndNeverLargerThanItCame(int width, int height, String sizes)
      throws IOException {
    var files = PictureFiles.read(jpeg(width, height)).inOurSizes();

    assertThat(files.stream().map(PictureFiles.File::longerSide))
        .containsExactlyElementsOf(PictureFiles.SIDES);
    assertThat(files.stream().map(file -> sizeOf(file.jpeg()))).containsExactly(sizes.split(" "));
  }

  /** An app cuts a picture of another shape, and then half of a phone is missing. */
  @ParameterizedTest
  @CsvSource({
    "2000, 1050, 0, 0",
    "1000, 1000, 285, 0",
    "500, 2000, 521, 0",
    "2000, 500, 0, 165",
    // Never larger than it came.
    "640, 480, 280, 75",
  })
  void thePreviewShowsAllOfItOnWhite(int width, int height, int left, int top) throws IOException {
    byte[] file = PictureFiles.read(jpeg(width, height)).preview();

    assertThat(sizeOf(file)).isEqualTo("1200x630");
    var preview = ImageIO.read(new ByteArrayInputStream(file));
    // It is red on the left and blue on the right. A JPEG mixes the colours a little at each edge.
    assertThat(isNear(Color.RED, preview.getRGB(left + 8, top + 8))).isTrue();
    assertThat(isNear(Color.BLUE, preview.getRGB(1200 - left - 8, 630 - top - 8))).isTrue();
    if (left > 0) {
      assertThat(isNear(Color.WHITE, preview.getRGB(left - 8, 315))).isTrue();
      assertThat(isNear(Color.WHITE, preview.getRGB(1200 - left + 8, 315))).isTrue();
    }
    if (top > 0) {
      assertThat(isNear(Color.WHITE, preview.getRGB(600, top - 8))).isTrue();
      assertThat(isNear(Color.WHITE, preview.getRGB(600, 630 - top + 8))).isTrue();
    }
  }

  /** No photo is as hard to make small as one where no dot is like the next one. */
  @Test
  void thePreviewIsSmallEnoughForWhatsApp() throws IOException {
    var picture = new BufferedImage(1200, 630, BufferedImage.TYPE_INT_RGB);
    var random = new Random(1);
    for (int x = 0; x < 1200; x++) {
      for (int y = 0; y < 630; y++) {
        picture.setRGB(x, y, random.nextInt(0x1000000));
      }
    }
    var upload = new ByteArrayOutputStream();
    ImageIO.write(picture, "jpeg", upload);

    var files = PictureFiles.read(upload.toByteArray());

    assertThat(files.inOurSizes().getLast().jpeg()).hasSizeGreaterThan(300_000);
    assertThat(files.preview()).hasSizeLessThanOrEqualTo(300_000);
  }

  @Test
  void theColoursStay() throws IOException {
    var largest = PictureFiles.read(jpeg(800, 800)).inOurSizes().getLast();

    var painted = ImageIO.read(new ByteArrayInputStream(largest.jpeg()));

    // The left half is red, and the right half is blue.
    assertThat(new Color(painted.getRGB(100, 400)).getRed()).isGreaterThan(240);
    assertThat(new Color(painted.getRGB(700, 400)).getBlue()).isGreaterThan(240);
    assertThat(new Color(painted.getRGB(700, 400)).getRed()).isLessThan(15);
  }

  @Test
  void nothingElseOfTheFileIsKept() throws IOException {
    byte[] photo = jpeg(800, 600);
    byte[] secret = "taken at 19.0760 N, 72.8777 E <script>".getBytes(StandardCharsets.US_ASCII);
    // After the first two bytes stands a part of the kind where phones write such things.
    var withSecret = new ByteArrayOutputStream();
    withSecret.write(photo, 0, 2);
    withSecret.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE1, 0, (byte) (secret.length + 2)});
    withSecret.writeBytes(secret);
    withSecret.write(photo, 2, photo.length - 2);
    withSecret.writeBytes(secret);

    var files = PictureFiles.read(withSecret.toByteArray()).inOurSizes();

    assertThat(files)
        .allSatisfy(
            file ->
                assertThat(new String(file.jpeg(), StandardCharsets.ISO_8859_1))
                    .doesNotContain("taken", "script"));
    assertThat(
            new String(
                PictureFiles.read(withSecret.toByteArray()).preview(),
                StandardCharsets.ISO_8859_1))
        .doesNotContain("taken", "script");
  }

  static Stream<Map.Entry<String, byte[]>> noPictures() throws IOException {
    byte[] photo = jpeg(800, 600);
    var png = new ByteArrayOutputStream();
    ImageIO.write(painted(800, 600), "png", png);
    return Map.of(
            "nothing", new byte[0],
            "a web page", "<!doctype html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8),
            "a drawing made of text", "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8),
            "another kind of picture", png.toByteArray(),
            "only the beginning of a JPEG", Arrays.copyOf(photo, 3),
            "half a JPEG", Arrays.copyOf(photo, photo.length / 2),
            "a page with the first bytes of a JPEG", withFirstBytesOf(photo, "<html><script>alert(1)</script>"))
        .entrySet()
        .stream();
  }

  @ParameterizedTest
  @MethodSource("noPictures")
  void whatIsNoWholeJpegIsRefused(Map.Entry<String, byte[]> file) {
    assertThatThrownBy(() -> PictureFiles.read(file.getValue()))
        .isInstanceOf(ServiceException.class)
        .extracting(e -> ((ServiceException) e).errorCode())
        .isEqualTo(MediaErrorCode.PICTURE_UNREADABLE);
  }

  @ParameterizedTest
  @CsvSource({"639, 639", "2001, 100", "100, 2001"})
  void tooSmallOrTooLargeIsRefused(int width, int height) throws IOException {
    byte[] file = jpeg(width, height);

    assertThatThrownBy(() -> PictureFiles.read(file))
        .isInstanceOf(ServiceException.class)
        .extracting(e -> ((ServiceException) e).errorCode())
        .isEqualTo(MediaErrorCode.PICTURE_WRONG_SIZE);
  }

  /** It would need 12 GB of memory, so this also shows that nobody paints it. */
  @Test
  void aSmallFileThatClaimsToBeAnEnormousPictureIsNotPainted() throws IOException {
    byte[] file = jpeg(800, 600);
    int frame = placeOf(file, 0xC0);
    // After these two bytes come two with the length, one with the depth, and then height and width.
    Arrays.fill(file, frame + 5, frame + 9, (byte) 0xFD);

    assertThatThrownBy(() -> PictureFiles.read(file))
        .isInstanceOf(ServiceException.class)
        .hasMessageContaining("65021 by 65021 pixels");
  }

  /** Each pass costs time for the whole picture, so this file of 100 KB would take minutes. */
  @Test
  void aSmallFileWithThousandsOfPassesIsNotPainted() throws IOException {
    byte[] file = progressiveJpeg(1600, 1600);
    assertThat(PictureFiles.read(file).size()).isEqualTo(new PictureFiles.Size(1600, 1600));

    int lastPass = file.length - 2;
    while (file[lastPass] != (byte) 0xFF || file[lastPass + 1] != (byte) 0xDA) {
      lastPass--;
    }
    byte[] pass = Arrays.copyOfRange(file, lastPass, file.length - 2);
    var bomb = new ByteArrayOutputStream();
    bomb.write(file, 0, file.length - 2);
    for (int repeated = 0; repeated < 5_000; repeated++) {
      bomb.writeBytes(Arrays.copyOf(pass, 14));
    }
    bomb.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xD9});

    assertTimeout(
        Duration.ofSeconds(2),
        () ->
            assertThatThrownBy(() -> PictureFiles.read(bomb.toByteArray()))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("too many passes"));
  }

  /** Where the part of this kind begins. */
  private static int placeOf(byte[] jpeg, int kind) {
    int at = 0;
    while (jpeg[at] != (byte) 0xFF || jpeg[at + 1] != (byte) kind) {
      at++;
    }
    return at;
  }

  private static byte[] progressiveJpeg(int width, int height) throws IOException {
    var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    var settings = writer.getDefaultWriteParam();
    settings.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
    var file = new ByteArrayOutputStream();
    try (var output = new MemoryCacheImageOutputStream(file)) {
      writer.setOutput(output);
      writer.write(null, new IIOImage(painted(width, height), null, null), settings);
    }
    writer.dispose();
    return file.toByteArray();
  }

  private static byte[] withFirstBytesOf(byte[] photo, String text) {
    var file = new ByteArrayOutputStream();
    file.write(photo, 0, 20);
    file.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    return file.toByteArray();
  }

  private static boolean isNear(Color wanted, int rgb) {
    var seen = new Color(rgb);
    return Math.abs(wanted.getRed() - seen.getRed()) < 20
        && Math.abs(wanted.getGreen() - seen.getGreen()) < 20
        && Math.abs(wanted.getBlue() - seen.getBlue()) < 20;
  }

  private static String sizeOf(byte[] jpeg) {
    try {
      var picture = ImageIO.read(new ByteArrayInputStream(jpeg));
      return picture.getWidth() + "x" + picture.getHeight();
    } catch (IOException e) {
      throw new AssertionError("it cannot be read", e);
    }
  }

  private static byte[] jpeg(int width, int height) throws IOException {
    var file = new ByteArrayOutputStream();
    ImageIO.write(painted(width, height), "jpeg", file);
    return file.toByteArray();
  }

  private static BufferedImage painted(int width, int height) {
    var picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    var painter = picture.createGraphics();
    painter.setColor(Color.RED);
    painter.fillRect(0, 0, width / 2, height);
    painter.setColor(Color.BLUE);
    painter.fillRect(width / 2, 0, width, height);
    painter.dispose();
    return picture;
  }
}
