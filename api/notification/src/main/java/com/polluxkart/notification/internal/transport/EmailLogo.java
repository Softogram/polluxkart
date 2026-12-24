package com.polluxkart.notification.internal.transport;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * The logo at the top of every email, the power p on its tile. It travels inside the email, so an email still
 * loads nothing, nobody learns when it was opened, and apps that block pictures from the internet show it too.
 * The website's drawing paints it ({@code make logo}), and the layout of the emails shows it as {@code cid:logo}.
 */
public final class EmailLogo {

  /** What the layout of the emails names the picture by. */
  public static final String CONTENT_ID = "logo";

  static final String FILE_NAME = "logo.png";
  static final String TYPE = "image/png";

  private static final byte[] PICTURE = read();

  private EmailLogo() {}

  /** A copy of the picture, so that nobody can change it for the emails after. */
  public static byte[] picture() {
    return PICTURE.clone();
  }

  private static byte[] read() {
    try (var file = EmailLogo.class.getResourceAsStream("/pictures/" + FILE_NAME)) {
      if (file == null) {
        throw new IllegalStateException("the picture of the logo is missing: pictures/" + FILE_NAME);
      }
      return file.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
