package com.polluxkart.notification.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.OurShop;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class SesEmailSenderTest {

  private static final EmailAddress SHOP = new EmailAddress("shop@polluxkart.test");
  private static final OutgoingEmail EMAIL =
      new OutgoingEmail(
          new EmailAddress("priya@example.com"), "₹1,299 paid", "Thank you.", "<p>Thank you.</p>");

  private AmazonStandIn amazon;

  @BeforeEach
  void start() throws IOException {
    amazon = new AmazonStandIn();
    amazon.answer = "{\"MessageId\":\"0109-made-up\"}";
  }

  @AfterEach
  void stop() {
    amazon.close();
  }

  @Test
  void handsTheEmailOver() {
    assertThat(sender(Duration.ofSeconds(5)).send(EMAIL)).isEqualTo("0109-made-up");

    assertThat(amazon.requests).hasSize(1);
    var request = amazon.requests.getFirst();
    assertThat(request.path()).isEqualTo("/v2/email/outbound-emails");
    assertThat(request.rights()).contains("/ap-south-1/ses/aws4_request");
    assertThat(request.body())
        .isEqualTo(
            new JsonMapper()
                .readTree(
                    """
                    {
                      "FromEmailAddress": "{shop} <shop@polluxkart.test>",
                      "Destination": {"ToAddresses": ["priya@example.com"]},
                      "Content": {"Simple": {
                        "Subject": {"Data": "₹1,299 paid", "Charset": "UTF-8"},
                        "Body": {
                          "Text": {"Data": "Thank you.", "Charset": "UTF-8"},
                          "Html": {"Data": "<p>Thank you.</p>", "Charset": "UTF-8"}
                        },
                        "Attachments": [{
                          "RawContent": "{logo}",
                          "ContentDisposition": "INLINE",
                          "FileName": "logo.png",
                          "ContentId": "logo",
                          "ContentTransferEncoding": "BASE64",
                          "ContentType": "image/png"
                        }]
                      }}
                    }
                    """.replace("{shop}", OurShop.NAME)
                        .replace(
                            "{logo}", Base64.getEncoder().encodeToString(EmailLogo.picture()))));
  }

  @ParameterizedTest
  @CsvSource({
    "400, BadRequestException,               false",
    "400, MessageRejected,                   true",
    "400, MailFromDomainNotVerifiedException, true",
    "400, SendingPausedException,            true",
    "403, AccessDeniedException,             true",
    "429, TooManyRequestsException,          true",
    "500, InternalFailure,                   true",
    "503, ServiceUnavailable,                true"
  })
  void aRefusalIsOneTryAndNamesOnlyItsKind(int status, String error, boolean canWorkLater) {
    amazon.status = status;
    amazon.error = error;
    amazon.answer = "{\"message\":\"Address priya@example.com is not verified\"}";

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofSeconds(5)).send(EMAIL));

    assertThat(refused).hasMessage(status + " " + error).hasNoCause();
    assertThat(refused.canWorkLater()).isEqualTo(canWorkLater);
    assertThat(amazon.requests).as("a second try at once could send it twice").hasSize(1);
  }

  @Test
  void doesNotWaitForEverForAnAnswer() {
    amazon.silent = true;

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofMillis(300)).send(EMAIL));

    assertThat(refused.canWorkLater()).isTrue();
    assertThat(refused.getMessage()).matches("[A-Za-z]+");
    assertThat(amazon.requests).hasSize(1);
  }

  @Test
  void aServiceThatCannotBeReachedIsAnErrorLikeAnyOther() {
    amazon.close();

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofSeconds(5)).send(EMAIL));

    assertThat(refused.canWorkLater()).isTrue();
    assertThat(refused).hasNoCause();
  }

  /** The program starts with these two, also where Amazon cannot be reached yet. */
  @Test
  void thoseForTheServersStartWithoutAnyKey() {
    var service = URI.create("ses://ap-south-1/123456789012/bounces");

    assertThatCode(() -> MailServices.senderAt(service, SHOP)).doesNotThrowAnyException();
    assertThatCode(() -> MailServices.reportsOf(service)).doesNotThrowAnyException();
  }

  private EmailSender sender(Duration longestWait) {
    return new SesEmailSender(amazon.amazon(longestWait), SHOP);
  }
}
