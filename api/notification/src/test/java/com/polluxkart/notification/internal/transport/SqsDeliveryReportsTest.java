package com.polluxkart.notification.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.internal.transport.DeliveryReports.Report;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkException;
import tools.jackson.databind.json.JsonMapper;

class SqsDeliveryReportsTest {

  private AmazonStandIn amazon;

  @BeforeEach
  void start() throws IOException {
    amazon = new AmazonStandIn();
  }

  @AfterEach
  void stop() {
    amazon.close();
  }

  @Test
  void readsWhatWaitsInTheQueue() {
    // Amazon's library compares the text with this fingerprint of it.
    amazon.answer =
        """
        {"Messages": [{
          "MessageId": "made-up",
          "ReceiptHandle": "receipt-1",
          "MD5OfBody": "5d41402abc4b2a76b9719d911017c592",
          "Body": "hello"
        }]}
        """;

    assertThat(reports().next()).containsExactly(new Report("hello", "receipt-1"));

    assertThat(amazon.requests).hasSize(1);
    var request = amazon.requests.getFirst();
    assertThat(request.action()).isEqualTo("AmazonSQS.ReceiveMessage");
    assertThat(request.rights()).contains("/ap-south-1/sqs/aws4_request");
    assertThat(request.body())
        .isEqualTo(
            new JsonMapper()
                .readTree(
                    """
                    {
                      "QueueUrl": "https://sqs.ap-south-1.amazonaws.com/123456789012/bounces",
                      "MaxNumberOfMessages": 10,
                      "WaitTimeSeconds": 1
                    }
                    """));
  }

  @Test
  void anEmptyQueueIsNoReport() {
    assertThat(reports().next()).isEmpty();
  }

  @Test
  void takesOneOutOfTheQueue() {
    reports().done(new Report("hello", "receipt-1"));

    assertThat(amazon.requests).hasSize(1);
    var request = amazon.requests.getFirst();
    assertThat(request.action()).isEqualTo("AmazonSQS.DeleteMessage");
    assertThat(request.body())
        .isEqualTo(
            new JsonMapper()
                .readTree(
                    """
                    {
                      "QueueUrl": "https://sqs.ap-south-1.amazonaws.com/123456789012/bounces",
                      "ReceiptHandle": "receipt-1"
                    }
                    """));
  }

  @Test
  void aQueueThatCannotBeReadIsAnErrorAfterOneTry() {
    amazon.status = 403;
    amazon.error = "AccessDeniedException";

    assertThatThrownBy(() -> reports().next()).isInstanceOf(SdkException.class);

    assertThat(amazon.requests).hasSize(1);
  }

  /** The text of a report names the person, so it may not reach a log by accident. */
  @Test
  void aReportDoesNotPrintItsText() {
    assertThat(new Report("priya@example.com", "receipt-1")).hasToString("[report]");
  }

  @Test
  void theFakeInboxNeverReportsAnything() {
    assertThat(MailServices.reportsOf(URI.create("smtp://localhost:1025")).next()).isEmpty();
  }

  private DeliveryReports reports() {
    return new SqsDeliveryReports(amazon.amazon(Duration.ofSeconds(5)), "123456789012/bounces");
  }
}
