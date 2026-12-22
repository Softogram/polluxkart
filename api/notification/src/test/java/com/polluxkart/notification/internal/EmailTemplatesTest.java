package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.DataExportedEmail;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.shared.EmailAddress;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class EmailTemplatesTest {

  private static final Path FILES = Path.of("src/main/resources/email");
  private static final EmailAddress PRIYA = new EmailAddress("priya@example.com");
  private static final Instant UNTIL = Instant.parse("2026-12-21T18:45:00Z");
  private static final Path PREVIEWS = Path.of("target/emails");
  private static final Map<String, Record> EXAMPLES =
      Map.of(
          "confirm-address", new ConfirmAddressEmail("/verify-email#a1", UNTIL),
          "already-registered", new AlreadyRegisteredEmail(),
          "reset-password", new ResetPasswordEmail("/reset-password#a1", UNTIL),
          "password-changed", new PasswordChangedEmail(UNTIL),
          "authenticator-set-up", new AuthenticatorSetUpEmail(UNTIL),
          "data-exported", new DataExportedEmail(UNTIL));

  private final EmailTemplates templates =
      new EmailTemplates(new SiteSettings("https://shop.test"));

  @Test
  void theEmailThatConfirmsAnAddress() {
    var email =
        templates.fill(
            "confirm-address",
            PRIYA,
            new ConfirmAddressEmail("/verify-email#a1&x=2", UNTIL));

    assertThat(email.to()).isEqualTo(PRIYA);
    assertThat(email.subject()).isEqualTo("Confirm your email address for PolluxKart");
    // 18:45 in London is a quarter past midnight in India, on the next day.
    assertThat(email.text())
        .isEqualTo(
            """
            You are nearly done. Open this page and enter the password that you chose:

            https://shop.test/verify-email#a1&x=2

            The link works until 22 December 2026, 12:15 AM, Indian time.

            If you did not create an account at PolluxKart, ignore this email. No account is made without you.

            --\s
            PolluxKart
            We never ask for your password or a code, not by email and not by phone.
            """);
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/verify-email#a1&amp;x=2\"")
        .contains("<span>22 December 2026, 12:15 AM</span>");
  }

  @Test
  void theEmailToSomebodyWhoHasAnAccountAlready() {
    var email = templates.fill("already-registered", PRIYA, new AlreadyRegisteredEmail());

    assertThat(email.subject()).isEqualTo("You already have a PolluxKart account");
    assertThat(email.text())
        .contains("so nothing was changed", "\nhttps://shop.test/login\n", "If it was not you")
        .contains("\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/login\"")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailThatLeadsToANewPassword() {
    var email =
        templates.fill("reset-password", PRIYA, new ResetPasswordEmail("/reset-password#a1", UNTIL));

    assertThat(email.subject()).isEqualTo("Choose a new password for PolluxKart");
    assertThat(email.text())
        .isEqualTo(
            """
            Somebody asked for a new password for your account at PolluxKart. If it was you, choose one here:

            https://shop.test/reset-password#a1

            The link works once, until 22 December 2026, 12:15 AM, Indian time.

            If it was not you, ignore this email. Your password stays as it is.

            --\s
            PolluxKart
            We never ask for your password or a code, not by email and not by phone.
            """);
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/reset-password#a1\"")
        .contains("<span>22 December 2026, 12:15 AM</span>");
  }

  @Test
  void theEmailAboutAnAppForCodes() {
    var email = templates.fill("authenticator-set-up", PRIYA, new AuthenticatorSetUpEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("An app for your PolluxKart codes was set up");
    assertThat(email.text())
        .contains("since 22 December 2026, 12:15 AM, Indian time.")
        .contains("If it was not you", "\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("22 December 2026, 12:15 AM")
        .contains("href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailAboutAChangedPassword() {
    var email = templates.fill("password-changed", PRIYA, new PasswordChangedEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("Your PolluxKart password was changed");
    assertThat(email.text())
        .contains("was changed on 22 December 2026, 12:15 AM, Indian time.")
        .contains("If it was not you", "\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  @Test
  void theEmailAboutACopyOfTheData() {
    var email = templates.fill("data-exported", PRIYA, new DataExportedEmail(UNTIL));

    assertThat(email.subject()).isEqualTo("You downloaded a copy of your PolluxKart data");
    assertThat(email.text())
        .isEqualTo(
            """
            On 22 December 2026, 12:15 AM, Indian time, somebody who was signed in to your account downloaded a\
             copy of the data that PolluxKart keeps about you.

            If it was you, there is nothing to do.

            If it was not you, choose a new password now. That signs out everybody who uses your account:

            https://shop.test/forgot-password

            --\s
            PolluxKart
            We never ask for your password or a code, not by email and not by phone.
            """);
    assertThat(email.html())
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .contains("<a href=\"https://shop.test/forgot-password\"");
  }

  /** The files of this test are under src/test, and their values come from a shopper who means harm. */
  record Order(String name, List<String> products) {}

  @Test
  void aValueIsNeverMoreThanText() {
    var email =
        templates.fill(
            "sample",
            PRIYA,
            new Order(
                "<script>alert(1)</script> \"Priya\"\r\nBcc: everybody@example.com",
                List.of("<img src=x onerror=alert(1)>", "${7 * 7} [[${7 * 7}]] T(java.lang.Runtime)")));

    assertThat(email.html())
        .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
        .contains("title=\"&lt;script&gt;alert(1)&lt;/script&gt; &quot;Priya&quot;")
        .contains("<li>&lt;img src=x onerror=alert(1)&gt;</li>")
        .contains("<li>${7 * 7} [[${7 * 7}]] T(java.lang.Runtime)</li>")
        .doesNotContain("<script", "<img", "49");
    assertThat(email.subject())
        .as("what follows the line break is not a new line in the head of the email")
        .isEqualTo("Your order, <script>alert(1)</script> \"Priya\"");
    assertThat(email.text()).contains("- <img src=x onerror=alert(1)>\n").doesNotContain("49");
  }

  @Test
  void aTemplateWithoutASubjectIsRefused() {
    assertThatThrownBy(() -> templates.fill("no-subject", PRIYA, new Order("Priya", List.of())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("no-subject.txt does not start with a subject");
  }

  /** It also writes each one into target/emails, where a person can open it in a browser. */
  @ParameterizedTest
  @MethodSource("names")
  void everyEmailLooksLikeOurs(String name) throws IOException {
    assertThat(EXAMPLES).as("an example of every email").containsKey(name);

    var email = templates.fill(name, PRIYA, EXAMPLES.get(name));
    Files.writeString(Files.createDirectories(PREVIEWS).resolve(name + ".html"), email.html());

    assertThat(email.html())
        .startsWith("<!doctype html>\n<html lang=\"en\">")
        .contains("<title>" + email.subject() + "</title>")
        .contains("<h1 ", "PolluxKart never asks for your password")
        .doesNotContain(" th:", "<th:", "<!--");
    assertThat(email.html())
        .as("whatever an email loads tells somebody that it was opened")
        .doesNotContain("src=", "url(", "<link", "<style", "background=");
    assertThat(found("href=\"([^\"]*)\"", email.html()))
        .isNotEmpty()
        .allSatisfy(link -> assertThat(link).startsWith("https://shop.test/"));
    assertThat(found("(?:color:|solid) ([^;]+);", email.html())).isSubsetOf(coloursOfTheTheme());
    assertThat(email.html())
        .as("white on our teal is too faint to read, and the browser tests let it pass for the website")
        .doesNotContain("; color: #ffffff");
    assertThat(email.text()).endsWith("\n\n" + Files.readString(FILES.resolve("parts/footer.txt")));
  }

  @ParameterizedTest
  @MethodSource("files")
  void noFileHasAWayToPutInAValueAsCode(Path file) throws IOException {
    String template = Files.readString(file);

    if (file.toString().endsWith(".html")) {
      // Each of these puts a value into the page as it is, so a shopper's name could be a script.
      assertThat(template).doesNotContain("th:utext", "[(", "th:on");
    }
    assertThat(template).as("a long dash").doesNotContain("\u2014");
  }

  static List<Path> files() throws IOException {
    try (var files = Files.walk(FILES)) {
      return files.filter(Files::isRegularFile).sorted().toList();
    }
  }

  static List<String> names() throws IOException {
    return files().stream()
        .filter(file -> file.getParent().equals(FILES))
        .map(file -> file.getFileName().toString().replaceFirst("\\.[a-z]+$", ""))
        .distinct()
        .toList();
  }

  private static List<String> found(String pattern, String html) {
    return Pattern.compile(pattern).matcher(html).results().map(match -> match.group(1)).toList();
  }

  /** The website writes them as hue, saturation and lightness. Many email apps know only the other form. */
  private static List<String> coloursOfTheTheme() throws IOException {
    return Pattern.compile("--[a-z0-9-]+: ([0-9]+) ([0-9]+)% ([0-9]+)%;")
        .matcher(Files.readString(Path.of("../../web/src/styles/globals.css")))
        .results()
        .map(
            colour ->
                hex(
                    Integer.parseInt(colour.group(1)),
                    Integer.parseInt(colour.group(2)) / 100.0,
                    Integer.parseInt(colour.group(3)) / 100.0))
        .toList();
  }

  private static String hex(int hue, double saturation, double lightness) {
    double strength = saturation * Math.min(lightness, 1 - lightness);
    var hex = new StringBuilder("#");
    for (int offset : new int[] {0, 8, 4}) {
      double step = (offset + hue / 30.0) % 12;
      double part = Math.clamp(Math.min(step - 3, 9 - step), -1, 1);
      hex.append("%02x".formatted(Math.round(255 * (lightness - strength * part))));
    }
    return hex.toString();
  }
}
