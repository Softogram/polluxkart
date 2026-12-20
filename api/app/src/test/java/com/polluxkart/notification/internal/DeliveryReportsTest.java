package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.MovableClock;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.internal.transport.DeliveryReports;
import com.polluxkart.shared.EmailAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the shop does after Amazon's mail service says that an email bounced or was called spam. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class DeliveryReportsTest {

  private static final EmailAddress PRIYA = new EmailAddress("priya.sharma@example.com");

  @Autowired private NotificationSettings settings;
  @Autowired private EmailTemplates templates;
  @Autowired private JdbcTemplate database;
  @Autowired private JdbcClient client;

  private final MovableClock clock = new MovableClock();
  private final List<EmailAddress> inbox = new ArrayList<>();
  private final Queue queue = new Queue();
  private Suppressions suppressions;
  private Notifications notification;
  private SendEmails sending;
  private ReadDeliveryReports reading;

  /** Like Amazon's: it hands out ten at most, and each of them again until it is taken out. */
  private static final class Queue implements DeliveryReports {

    private final List<Report> waiting = new ArrayList<>();
    private int asked;
    private Runnable whenOneIsDone = () -> {};

    void add(String text) {
      waiting.add(new Report(text, "receipt-" + waiting.size()));
    }

    @Override
    public List<Report> next() {
      asked++;
      return waiting.stream().limit(10).toList();
    }

    @Override
    public void done(Report report) {
      whenOneIsDone.run();
      assertThat(waiting.remove(report)).isTrue();
    }
  }

  @BeforeEach
  void startWithNothing() {
    database.update("DELETE FROM notification.email_outbox");
    database.update("DELETE FROM notification.email_suppressions");
    var outbox = new Outbox(client, clock);
    suppressions = new Suppressions(client, clock);
    notification = new Notifications(templates, outbox, settings);
    sending =
        new SendEmails(
            outbox,
            suppressions,
            settings,
            email -> {
              inbox.add(email.to());
              return "made-up-id-" + inbox.size();
            });
    reading = new ReadDeliveryReports(queue, suppressions, outbox);
  }

  @AfterEach
  void nothingPersonalIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, PRIYA.value(), "Priya.Sharma", "rahul");
  }

  @Test
  void aMailboxThatDoesNotExistGetsNoSecondEmail(CapturedOutput output) {
    send("identity.confirm_address/1", PRIYA);
    queue.add(bounce("Permanent", PRIYA.value()));

    assertThat(reading.run()).isEqualTo(1);
    send("identity.confirm_address/2", PRIYA);

    assertThat(inbox).hasSize(1);
    assertThat(queue.waiting).isEmpty();
    assertThat(suppressed()).containsExactly(Map.of("email", PRIYA.value(), "reason", "BOUNCE"));
    assertThat(
            database.queryForMap(
                "SELECT status, content FROM notification.email_outbox"
                    + " WHERE dedupe_key = 'identity.confirm_address/2'"))
        .as("nobody needs its text any more")
        .containsEntry("status", "SUPPRESSED")
        .containsEntry("content", null);
    assertThat(Logs.withEvent(output, "email_bounced"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("suppressed").asBoolean()).isTrue();
              assertThat(line.path("providerMessageId").asString()).isEqualTo("made-up-id-1");
              assertThat(line.path("emailKey").asString())
                  .as("what leads to the account or the order")
                  .isEqualTo("identity.confirm_address/1");
            });
    assertThat(Logs.withEvent(output, "email_suppressed"))
        .singleElement()
        .satisfies(
            line ->
                assertThat(line.path("emailKey").asString())
                    .isEqualTo("identity.confirm_address/2"));
  }

  @Test
  void anEmailThatWaitedWhenTheReportCameIsNotSentEither() {
    notification.send("identity.confirm_address/1", PRIYA, email());
    queue.add(bounce("Permanent", PRIYA.value()));
    reading.run();

    assertThat(sending.run()).as("emails sent").isZero();

    assertThat(inbox).isEmpty();
    assertThat(sending.run()).isZero();
  }

  @Test
  void everybodyElseStillGetsTheirs() {
    var rahul = new EmailAddress("rahul@example.com");
    queue.add(bounce("Permanent", PRIYA.value()));
    reading.run();

    notification.send("identity.confirm_address/1", PRIYA, email());
    notification.send("identity.confirm_address/2", rahul, email());
    sending.run();

    assertThat(inbox).containsExactly(rahul);
  }

  @Test
  void capitalLettersMakeNoDifference() {
    queue.add(bounce("Permanent", "Priya.Sharma@Example.com"));
    reading.run();

    send("identity.confirm_address/1", PRIYA);

    assertThat(inbox).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"Transient", "Undetermined"})
  void aMailboxThatIsFullTodayGetsTheNextEmail(String kind, CapturedOutput output) {
    queue.add(bounce(kind, PRIYA.value()));
    assertThat(reading.run()).isEqualTo(1);

    send("identity.confirm_address/1", PRIYA);

    assertThat(inbox).containsExactly(PRIYA);
    assertThat(Logs.withEvent(output, "email_bounced"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("suppressed").asBoolean()).isFalse();
              assertThat(line.path("emailKey").asString()).isEqualTo("unknown");
            });
  }

  /** Many mail services say only that somebody complained, and not why. */
  @ParameterizedTest
  @CsvSource({
    "'',                                        true",
    "'\"complaintFeedbackType\": null,',        true",
    "'\"complaintFeedbackType\": \"abuse\",',   true",
    "'\"complaintFeedbackType\": \"not-spam\",', false"
  })
  void whoeverCallsAnEmailSpamGetsNoOther(String kind, boolean stops, CapturedOutput output) {
    queue.add(
        """
        {"notificationType": "Complaint",
         "complaint": {%s "complainedRecipients": [{"emailAddress": "%s"}]},
         "mail": {"messageId": "made-up-id-1"}}
        """
            .formatted(kind, PRIYA.value()));
    assertThat(reading.run()).isEqualTo(1);

    send("identity.confirm_address/1", PRIYA);

    assertThat(inbox).hasSize(stops ? 0 : 1);
    assertThat(suppressed())
        .isEqualTo(
            stops ? List.of(Map.of("email", PRIYA.value(), "reason", "COMPLAINT")) : List.of());
    assertThat(Logs.withEvent(output, "email_called_spam")).hasSize(1);
  }

  @Test
  void theSameReportAgainChangesNothing() {
    queue.add(bounce("Permanent", PRIYA.value()));
    reading.run();
    var first = database.queryForList("SELECT * FROM notification.email_suppressions");
    clock.advance(Duration.ofDays(1));

    for (int i = 0; i < 10; i++) {
      queue.add(bounce("Permanent", PRIYA.value()));
    }
    assertThat(reading.run()).isEqualTo(10);

    assertThat(database.queryForList("SELECT * FROM notification.email_suppressions"))
        .isEqualTo(first);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "priya.sharma@example.com is not JSON",
        "[]",
        "{}",
        "{\"notificationType\": \"Something new\"}",
        "{\"notificationType\": \"Bounce\"}",
        "{\"notificationType\": \"Bounce\", \"bounce\": {\"bounceType\": \"Permanent\","
            + " \"bouncedRecipients\": [{\"emailAddress\": \"Priya.Sharma at example\"}]}}"
      })
  void oneThatCannotBeReadStaysAndHoldsUpNoOther(String text, CapturedOutput output) {
    queue.add(text);
    queue.add(bounce("Permanent", PRIYA.value()));

    assertThat(reading.run()).isEqualTo(1);

    assertThat(queue.waiting).extracting(DeliveryReports.Report::text).containsExactly(text);
    assertThat(suppressed()).hasSize(1);
    assertThat(Logs.withEvent(output, "email_report_unreadable"))
        .isNotEmpty()
        .allSatisfy(line -> assertThat(line.path("level").asString()).isEqualTo("ERROR"));
  }

  @Test
  void amazonsTestOfTheQueueIsNoProblem(CapturedOutput output) {
    queue.add("{\"notificationType\":\"AmazonSnsSubscriptionSucceeded\",\"message\":\"made up\"}");

    assertThat(reading.run()).isEqualTo(1);

    assertThat(queue.waiting).isEmpty();
    assertThat(Logs.withEvent(output, "email_report_unreadable")).isEmpty();
  }

  /** A server that dies before it has written the address down finds the report again. */
  @Test
  void aReportLeavesTheQueueOnlyAfterTheAddressIsWrittenDown() {
    var writtenDown = new ArrayList<Integer>();
    queue.whenOneIsDone = () -> writtenDown.add(suppressed().size());
    queue.add(bounce("Permanent", PRIYA.value()));

    reading.run();

    assertThat(writtenDown).containsExactly(1);
  }

  @Test
  void aQueueThatNeverEndsEndsTheRunAnyway() {
    for (int i = 0; i < 250; i++) {
      queue.add("{\"notificationType\": \"Delivery\"}");
    }

    assertThat(reading.run()).isEqualTo(200);
    assertThat(queue.asked).isEqualTo(20);
    assertThat(reading.run()).isEqualTo(50);
  }

  @Test
  void anAddressThatWorksAgainGetsEmailsAgain() {
    queue.add(bounce("Permanent", PRIYA.value()));
    reading.run();
    send("identity.confirm_address/1", PRIYA);

    assertThat(suppressions.lift(new EmailAddress("Priya.Sharma@example.com"))).isTrue();
    assertThat(suppressions.lift(PRIYA)).as("a second time").isFalse();
    send("identity.confirm_address/2", PRIYA);

    assertThat(inbox).as("only the new one, because an old link has expired").hasSize(1);
  }

  private void send(String key, EmailAddress to) {
    notification.send(key, to, email());
    sending.run();
  }

  private static ConfirmAddressEmail email() {
    return new ConfirmAddressEmail("/verify-email#a", Instant.parse("2026-12-20T10:00:00Z"));
  }

  /** As Amazon describes it, with some of what we do not need. */
  private static String bounce(String kind, String address) {
    return """
        {
          "notificationType": "Bounce",
          "bounce": {
            "feedbackId": "made-up",
            "bounceType": "%s",
            "bounceSubType": "General",
            "bouncedRecipients": [{
              "emailAddress": "%s",
              "action": "failed",
              "status": "5.1.1",
              "diagnosticCode": "smtp; 550 5.1.1 user unknown"
            }],
            "timestamp": "2026-12-20T10:00:00.000Z"
          },
          "mail": {
            "timestamp": "2026-12-20T09:59:59.000Z",
            "messageId": "made-up-id-1",
            "destination": ["%s"]
          }
        }
        """
        .formatted(kind, address, address);
  }

  private List<Map<String, Object>> suppressed() {
    return database.queryForList(
        "SELECT email::text, reason FROM notification.email_suppressions ORDER BY email");
  }
}
