package com.polluxkart.shipping.internal;

import com.polluxkart.shared.ServiceException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;

/**
 * A courier's tracking page for one parcel, with {@value #NUMBER} where the tracking number goes, such as
 * {@code https://courier.example/track/{number}}. A shopper's tracking link is only ever made from one of
 * these, so a link always leads to the courier's own website, whatever the tracking number holds.
 */
public final class TrackingPage {

  public static final String NUMBER = "{number}";

  private static final String HTTPS = "https://";
  private static final char[] HEX = "0123456789ABCDEF".toCharArray();

  private final String template;
  private final String host;

  private TrackingPage(String template, String host) {
    this.template = template;
    this.host = host;
  }

  /**
   * Reads what an admin typed, and stops at the first rule that it breaks. Nothing, or only spaces, means
   * that the courier has no tracking page.
   */
  public static @Nullable TrackingPage of(@Nullable String typed) {
    String text = typed == null ? "" : typed.strip();
    if (text.isEmpty()) {
      return null;
    }
    if (!text.startsWith(HTTPS)) {
      throw refused(ShippingErrorCode.TRACKING_PAGE_NOT_HTTPS, "it does not begin with https://");
    }
    int number = text.indexOf(NUMBER);
    String rest = number < 0 ? text : text.substring(0, number) + text.substring(number + NUMBER.length());
    if (number < 0 || rest.indexOf('{') >= 0 || rest.indexOf('}') >= 0) {
      throw refused(
          ShippingErrorCode.TRACKING_PAGE_WITHOUT_NUMBER, "it holds {number} other than once, or a brace");
    }
    String host = hostOf(text.replace(NUMBER, "1"));
    // In https://{number}.courier.example/ or https://courier.example{number} the number would be part of
    // the name of the website, and a number such as ".evil.example" would lead somewhere else.
    int endOfHost = firstOf(text, HTTPS.length(), "/?#");
    if (endOfHost < 0 || number < endOfHost) {
      throw refused(
          ShippingErrorCode.TRACKING_PAGE_NUMBER_TOO_EARLY, "{number} stands in the name of the website");
    }
    return new TrackingPage(text, host);
  }

  /** As it is kept, and as an admin sees it. */
  public String text() {
    return template;
  }

  /**
   * The shopper's link for this tracking number, which is encoded as one piece, so that no sign of it can end
   * a part of the address.
   */
  public String linkFor(TrackingNumber number) {
    return onWebsite(template.replace(NUMBER, encoded(number.value())), host);
  }

  /**
   * The second door: the link, if it is still {@code https://} on the website of its tracking page. It cannot
   * fail as long as the rules above and the encoding are right. If one of them is not, no shopper is sent to
   * another website.
   */
  static String onWebsite(String link, String host) {
    URI built;
    try {
      built = new URI(link);
    } catch (URISyntaxException notAnAddress) {
      throw new IllegalStateException("a tracking link is no web address", notAnAddress);
    }
    if (!"https".equals(built.getScheme()) || !host.equals(built.getHost())) {
      throw new IllegalStateException("a tracking link left the website of its tracking page");
    }
    return link;
  }

  /**
   * Letters from A to Z, digits, and {@code - . _ ~} stay. Every other byte of its UTF-8 becomes {@code %XX}.
   * Not {@code URLEncoder}, which writes a space as {@code +}, and in a path a {@code +} stays a {@code +}.
   */
  static String encoded(String value) {
    var out = new StringBuilder();
    for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
      int c = b & 0xFF;
      if (isUnreserved(c)) {
        out.append((char) c);
      } else {
        out.append('%').append(HEX[c >> 4]).append(HEX[c & 0xF]);
      }
    }
    return out.toString();
  }

  private static boolean isUnreserved(int c) {
    return (c >= 'A' && c <= 'Z')
        || (c >= 'a' && c <= 'z')
        || (c >= '0' && c <= '9')
        || c == '-'
        || c == '.'
        || c == '_'
        || c == '~';
  }

  /** Only plain printable signs, by the strict rules of web addresses, with a website and no user name. */
  private static String hostOf(String sample) {
    if (!sample.chars().allMatch(c -> c >= '!' && c <= '~')) {
      throw refused(ShippingErrorCode.TRACKING_PAGE_INVALID, "it holds a space or a sign outside ASCII");
    }
    URI address;
    try {
      address = new URI(sample);
    } catch (URISyntaxException notAnAddress) {
      throw refused(ShippingErrorCode.TRACKING_PAGE_INVALID, "it is no web address");
    }
    if (address.getHost() == null || address.getRawUserInfo() != null) {
      throw refused(ShippingErrorCode.TRACKING_PAGE_INVALID, "it has no website, or a user name");
    }
    return address.getHost();
  }

  private static int firstOf(String text, int from, String signs) {
    for (int i = from; i < text.length(); i++) {
      if (signs.indexOf(text.charAt(i)) >= 0) {
        return i;
      }
    }
    return -1;
  }

  private static ServiceException refused(ShippingErrorCode code, String why) {
    return new ServiceException(code, "tracking page refused: " + why);
  }
}
