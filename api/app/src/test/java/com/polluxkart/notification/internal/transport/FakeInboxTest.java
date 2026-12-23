package com.polluxkart.notification.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.OurShop;
import java.net.URI;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;

/** Sends to Mailpit, the fake inbox of our own machines, and reads the email there. */
class FakeInboxTest {

  private static final EmailAddress SHOP = new EmailAddress("shop@polluxkart.test");
  private static final OutgoingEmail EMAIL =
      new OutgoingEmail(
          new EmailAddress("priya@example.com"),
          "₹1,299 paid, प्रिया",
          "Thank you.\n\n₹1,299 arrived.\n",
          "<p>Thank you, <b>प्रिया</b>.</p>");

  private static final GenericContainer<?> MAILPIT =
      new GenericContainer<>("axllent/mailpit:v1")
          .withExposedPorts(1025, 8025)
          .waitingFor(Wait.forHttp("/readyz").forPort(8025));

  @BeforeAll
  static void start() {
    MAILPIT.start();
  }

  @AfterAll
  static void stop() {
    MAILPIT.stop();
  }

  @Test
  void anEmailArrivesAsItWasWritten() {
    var transport = "smtp://%s:%d".formatted(MAILPIT.getHost(), MAILPIT.getMappedPort(1025));

    String id = MailServices.senderAt(URI.create(transport), SHOP).send(EMAIL);

    var email =
        RestClient.create()
            .get()
            .uri(
                "http://%s:%d/api/v1/message/latest"
                    .formatted(MAILPIT.getHost(), MAILPIT.getMappedPort(8025)))
            .retrieve()
            .body(JsonNode.class);
    assertThat(id).contains(email.path("MessageID").asString()).hasSizeGreaterThan(10);
    assertThat(email.at("/From/Name").asString()).isEqualTo(OurShop.NAME);
    assertThat(email.at("/From/Address").asString()).isEqualTo("shop@polluxkart.test");
    assertThat(email.at("/To/0/Address").asString()).isEqualTo("priya@example.com");
    assertThat(email.path("Subject").asString()).isEqualTo("₹1,299 paid, प्रिया");
    assertThat(email.path("Text").asString().replace("\r", ""))
        .isEqualTo("Thank you.\n\n₹1,299 arrived.\n");
    assertThat(email.path("HTML").asString()).isEqualTo("<p>Thank you, <b>प्रिया</b>.</p>");
  }

  @Test
  void anInboxThatIsNotThereIsAFailureThatCanPass() {
    var refused =
        catchThrowableOfType(
            EmailNotSent.class,
            () -> MailServices.senderAt(URI.create("smtp://127.0.0.1:1"), SHOP).send(EMAIL));

    assertThat(refused.canWorkLater()).isTrue();
    assertThat(refused).hasMessage("MailSendException").hasNoCause();
  }
}
