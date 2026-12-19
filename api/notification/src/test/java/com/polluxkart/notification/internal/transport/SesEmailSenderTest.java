package com.polluxkart.notification.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.polluxkart.shared.EmailAddress;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Talks to a stand-in for Amazon's mail service, which answers the way Amazon describes it. */
class SesEmailSenderTest {

  private record Request(String path, String rights, JsonNode body) {}

  private static final OutgoingEmail EMAIL =
      new OutgoingEmail(
          new EmailAddress("priya@example.com"), "₹1,299 paid", "Thank you.", "<p>Thank you.</p>");

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final CountDownLatch testIsOver = new CountDownLatch(1);
  private HttpServer amazon;
  private int status = 200;
  private String error = "";
  private String answer = "{\"MessageId\":\"0109-made-up\"}";
  private boolean silent;

  @BeforeEach
  void start() throws IOException {
    amazon = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    amazon.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    amazon.createContext(
        "/",
        exchange -> {
          requests.add(
              new Request(
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  new JsonMapper().readTree(exchange.getRequestBody())));
          if (silent) {
            try {
              testIsOver.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          byte[] body = answer.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          if (!error.isEmpty()) {
            exchange.getResponseHeaders().add("x-amzn-ErrorType", error);
          }
          exchange.sendResponseHeaders(status, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    amazon.start();
  }

  @AfterEach
  void stop() {
    testIsOver.countDown();
    amazon.stop(0);
  }

  @Test
  void handsTheEmailOver() {
    assertThat(sender(Duration.ofSeconds(5)).send(EMAIL)).isEqualTo("0109-made-up");

    assertThat(requests).hasSize(1);
    var request = requests.getFirst();
    assertThat(request.path()).isEqualTo("/v2/email/outbound-emails");
    assertThat(request.rights()).contains("/ap-south-1/ses/aws4_request");
    assertThat(request.body())
        .isEqualTo(
            new JsonMapper()
                .readTree(
                    """
                    {
                      "FromEmailAddress": "PolluxKart <shop@polluxkart.test>",
                      "Destination": {"ToAddresses": ["priya@example.com"]},
                      "Content": {"Simple": {
                        "Subject": {"Data": "₹1,299 paid", "Charset": "UTF-8"},
                        "Body": {
                          "Text": {"Data": "Thank you.", "Charset": "UTF-8"},
                          "Html": {"Data": "<p>Thank you.</p>", "Charset": "UTF-8"}
                        }
                      }}
                    }
                    """));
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
    this.status = status;
    this.error = error;
    answer = "{\"message\":\"Address priya@example.com is not verified\"}";

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofSeconds(5)).send(EMAIL));

    assertThat(refused).hasMessage(status + " " + error).hasNoCause();
    assertThat(refused.canWorkLater()).isEqualTo(canWorkLater);
    assertThat(requests).as("a second try at once could send it twice").hasSize(1);
  }

  @Test
  void doesNotWaitForEverForAnAnswer() {
    silent = true;

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofMillis(300)).send(EMAIL));

    assertThat(refused.canWorkLater()).isTrue();
    assertThat(refused.getMessage()).matches("[A-Za-z]+");
    assertThat(requests).hasSize(1);
  }

  @Test
  void aServiceThatCannotBeReachedIsAnErrorLikeAnyOther() {
    amazon.stop(0);

    var refused =
        catchThrowableOfType(EmailNotSent.class, () -> sender(Duration.ofSeconds(5)).send(EMAIL));

    assertThat(refused.canWorkLater()).isTrue();
    assertThat(refused).hasNoCause();
  }

  /** The program starts with this one, also where Amazon cannot be reached yet. */
  @Test
  void theOneForTheServersStartsWithoutAnyKey() {
    assertThatCode(
            () ->
                EmailSenders.at(
                    URI.create("ses://ap-south-1"), new EmailAddress("shop@polluxkart.test")))
        .doesNotThrowAnyException();
  }

  private EmailSender sender(Duration longestWait) {
    return new SesEmailSender(
        "ap-south-1",
        new EmailAddress("shop@polluxkart.test"),
        StaticCredentialsProvider.create(AwsBasicCredentials.create("made-up", "made-up")),
        URI.create("http://127.0.0.1:" + amazon.getAddress().getPort()),
        longestWait);
  }
}
