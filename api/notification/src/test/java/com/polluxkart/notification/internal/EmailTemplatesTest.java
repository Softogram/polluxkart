package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.shared.EmailAddress;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class EmailTemplatesTest {

  private static final Path FILES = Path.of("src/main/resources/email");
  private static final EmailAddress PRIYA = new EmailAddress("priya@example.com");
  private static final Instant UNTIL = Instant.parse("2026-12-21T18:45:00Z");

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
            """);
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/verify-email#a1&amp;x=2\">")
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .doesNotContain("th:");
  }

  @Test
  void theEmailToSomebodyWhoHasAnAccountAlready() {
    var email = templates.fill("already-registered", PRIYA, new AlreadyRegisteredEmail());

    assertThat(email.subject()).isEqualTo("You already have a PolluxKart account");
    assertThat(email.text())
        .contains("so nothing was changed", "\nhttps://shop.test/login\n", "If it was not you")
        .contains("\nhttps://shop.test/forgot-password\n");
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/login\">")
        .contains("<a href=\"https://shop.test/forgot-password\">")
        .doesNotContain("th:");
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
            """);
    assertThat(email.html())
        .contains("<a href=\"https://shop.test/reset-password#a1\">")
        .contains("<span>22 December 2026, 12:15 AM</span>")
        .doesNotContain("th:");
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
        .contains("<a href=\"https://shop.test/forgot-password\">")
        .doesNotContain("th:");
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

  @ParameterizedTest
  @MethodSource("names")
  void everyTemplateFollowsTheRules(String name) throws IOException {
    String html = Files.readString(FILES.resolve(name + ".html"));
    String text = Files.readString(FILES.resolve(name + ".txt"));

    assertThat(text).startsWith("Subject: ");
    assertThat(html)
        .contains("<html lang=\"en\"", "<title>", "<h1>")
        // Each of these puts a value into the page as it is, so a shopper's name could be a script.
        .doesNotContain("th:utext", "[(", "th:on");
    assertThat(html + text).as("a long dash").doesNotContain("\u2014");
  }

  static List<String> names() throws IOException {
    try (var files = Files.list(FILES)) {
      return files
          .map(file -> file.getFileName().toString().replaceFirst("\\.[a-z]+$", ""))
          .distinct()
          .sorted()
          .toList();
    }
  }
}
