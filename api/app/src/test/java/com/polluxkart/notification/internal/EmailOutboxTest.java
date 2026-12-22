package com.polluxkart.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.MovableClock;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.internal.transport.EmailNotSent;
import com.polluxkart.notification.internal.transport.EmailSender;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.EncryptionKey;
import com.polluxkart.shared.OurShop;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The way of an email from the service that asks for it to the mail service, over a real database. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class EmailOutboxTest {

  private static final EmailAddress PRIYA = new EmailAddress("priya.sharma@example.com");
  private static final String PAGE = "/verify-email#zq81-secret";
  private static final ConfirmAddressEmail EMAIL =
      new ConfirmAddressEmail(PAGE, Instant.parse("2026-12-20T10:00:00Z"));

  @Autowired private NotificationApi notificationOfTheShop;
  @Autowired private NotificationSettings settings;
  @Autowired private EmailTemplates templates;
  @Autowired private JdbcTemplate database;
  @Autowired private JdbcClient client;
  @Autowired private PlatformTransactionManager transactions;

  private final MovableClock clock = new MovableClock();
  private final List<OutgoingEmail> inbox = new CopyOnWriteArrayList<>();
  private final AtomicInteger ids = new AtomicInteger();
  private Outbox outbox;
  private Notifications notification;

  @BeforeEach
  void startWithNoEmails() {
    database.update("DELETE FROM notification.email_outbox");
    outbox = new Outbox(client, clock);
    notification = new Notifications(templates, outbox, settings);
  }

  @AfterEach
  void nothingPersonalIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, PRIYA.value(), PAGE, "zq81-secret");
  }

  @Test
  void anEmailIsWrittenDownAndThenSent(CapturedOutput output) {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    assertThat(inbox).as("the caller does not wait for the mail service").isEmpty();
    assertThat(jobWith(this::deliver).run()).isEqualTo(1);

    assertThat(inbox).hasSize(1);
    assertThat(inbox.getFirst().to()).isEqualTo(PRIYA);
    assertThat(inbox.getFirst().text()).contains(PAGE);
    assertThat(onlyRow())
        .containsEntry("status", "SENT")
        .containsEntry("template", "confirm-address")
        .containsEntry("attempts", 1)
        .containsEntry("provider_message_id", "made-up-id-1")
        .containsEntry("content", null);
    assertThat(jobWith(this::deliver).run()).as("a second run").isZero();
    assertThat(Logs.withEvent(output, "email_queued")).hasSize(1);
    assertThat(Logs.withEvent(output, "email_sent"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("emailKey").asString()).isEqualTo("identity.confirm_address/1");
              assertThat(line.path("emailId").asString()).isEqualTo(onlyRow().get("id").toString());
              assertThat(line.path("providerMessageId").asString()).isEqualTo("made-up-id-1");
            });
  }

  /** The other tests build these parts themselves, to have a clock that they can move. */
  @Test
  void theShopItselfWritesEmailsDownToo() {
    notificationOfTheShop.send("identity.confirm_address/1", PRIYA, EMAIL);

    assertThat(onlyRow()).containsEntry("status", "PENDING");
    assertThatThrownBy(
            () ->
                new TransactionTemplate(transactions)
                    .executeWithoutResult(
                        open ->
                            notificationOfTheShop.send("identity.confirm_address/2", PRIYA, EMAIL)))
        .as("the caller could still take back what the email is about")
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("open transaction");
  }

  @Test
  void askingTwiceSendsOneEmailAlsoAfterItWasSent() {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    jobWith(this::deliver).run();
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    jobWith(this::deliver).run();

    assertThat(inbox).hasSize(1);
    assertThat(onlyRow()).containsEntry("status", "SENT");

    notification.send("identity.confirm_address/2", PRIYA, EMAIL);
    jobWith(this::deliver).run();
    assertThat(inbox).as("another key is another email").hasSize(2);
  }

  @Test
  void aKeyThatCouldNameAPersonIsRefused() {
    for (String key :
        List.of("identity.confirm_address/" + PRIYA.value(), "confirm/1", "identity.confirm", "")) {
      assertThatThrownBy(() -> notification.send(key, PRIYA, EMAIL))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("the key of an email has the form service.what_it_is/id-of-what-it-is-about");
    }
    assertThat(rows()).isEmpty();
  }

  @Test
  void whoeverReadsTheDatabaseFindsNeitherAddressNorLink() {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    var row = onlyRow();
    String content = new String((byte[]) row.get("content"), StandardCharsets.ISO_8859_1);
    assertThat(row.toString() + content).doesNotContain("priya", "shop.test", "zq81", OurShop.NAME);
  }

  /** Nothing but the database and the settings survives a restart. */
  @Test
  void anEmailSurvivesARestart() {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    var afterwards =
        new SendEmails(
            new Outbox(client, clock),
            new Suppressions(client, clock),
            settingsWithKey("made-up-key-of-more-than-32-characters"),
            this::deliver);
    assertThat(afterwards.run()).isEqualTo(1);
    assertThat(inbox).hasSize(1);
  }

  @Test
  void aMailServiceThatIsDownIsTriedForADayWithGrowingPauses(CapturedOutput output) {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    var tries = new ArrayList<Integer>();
    var minute = new AtomicInteger();
    var job =
        jobWith(
            email -> {
              tries.add(minute.get());
              throw new EmailNotSent("503 ServiceUnavailable", true);
            });

    for (; minute.get() <= 3 * 24 * 60; minute.incrementAndGet()) {
      job.run();
      clock.advance(Duration.ofMinutes(1));
    }

    assertThat(tries).hasSize(30).startsWith(0, 1, 3, 7, 15, 31, 63, 123, 183).endsWith(1383, 1443);
    assertThat(onlyRow()).containsEntry("status", "FAILED").containsEntry("attempts", 30);
    assertThat(Logs.withEvent(output, "email_failed"))
        .hasSize(29)
        .allSatisfy(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("WARN");
              assertThat(line.path("reason").asString()).isEqualTo("503 ServiceUnavailable");
            });
    assertThat(Logs.withEvent(output, "email_given_up"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("level").asString()).isEqualTo("ERROR"));
  }

  @Test
  void theStatementInTheRunbookSendsWhatWasGivenUp() throws IOException {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    jobWith(refusing(false)).run();
    assertThat(onlyRow()).containsEntry("status", "FAILED");

    String runbook = Files.readString(Path.of("../../docs/platform/runbook.md"));
    database.update(
        runbook
            .split("### Emails are late or given up")[1]
            .split("```sql")[1]
            .split("```")[0]);
    clock.advance(Duration.ofMinutes(1));
    jobWith(this::deliver).run();

    assertThat(inbox).hasSize(1);
    assertThat(onlyRow()).containsEntry("status", "SENT");
  }

  @Test
  void anEmailThatCanNeverBeSentIsGivenUpAtOnceAndHoldsUpNobody(CapturedOutput output) {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    clock.advance(Duration.ofSeconds(1));
    notification.send("identity.confirm_address/2", PRIYA, EMAIL);
    var tries = new AtomicInteger();

    int sent =
        jobWith(
                email -> {
                  if (tries.incrementAndGet() == 1) {
                    throw new EmailNotSent("400 BadRequestException", false);
                  }
                  return deliver(email);
                })
            .run();

    assertThat(sent).isEqualTo(1);
    assertThat(rows()).extracting(row -> row.get("status")).containsExactly("FAILED", "SENT");
    assertThat(Logs.withEvent(output, "email_given_up")).hasSize(1);
  }

  @Test
  void aMailServiceThatIsDownGetsOneTryInEachRun() {
    for (int i = 1; i <= 3; i++) {
      notification.send("identity.confirm_address/" + i, PRIYA, EMAIL);
    }
    var tries = new AtomicInteger();
    var job =
        jobWith(
            email -> {
              tries.incrementAndGet();
              throw new EmailNotSent("503 ServiceUnavailable", true);
            });

    job.run();
    assertThat(tries).hasValue(1);
    job.run();
    job.run();
    job.run();
    assertThat(tries).as("each email had its turn, and the fourth run had nothing to do").hasValue(3);

    clock.advance(Duration.ofMinutes(1));
    assertThat(jobWith(this::deliver).run()).isEqualTo(3);
  }

  /** The mail service has the email, and the server dies before it can write that down. */
  @Test
  void aServerThatDiesAfterSendingSendsItASecondTimeAndNotAThird() {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    assertThatThrownBy(
            () ->
                jobWith(
                        email -> {
                          deliver(email);
                          throw new Error("the power is gone");
                        })
                    .run())
        .hasMessage("the power is gone");
    assertThat(jobWith(this::deliver).run()).as("at once, it may still be on its way").isZero();

    clock.advance(Duration.ofMinutes(1));
    jobWith(this::deliver).run();
    clock.advance(Duration.ofDays(1));
    jobWith(this::deliver).run();

    assertThat(inbox).hasSize(2);
    assertThat(onlyRow()).containsEntry("status", "SENT");
  }

  @Test
  void twoServersAtOnceNeverSendTheSameEmail() throws Exception {
    var byBoth = new int[2];
    for (int round = 0; round < 10; round++) {
      for (int i = 0; i < 10; i++) {
        notification.send("identity.confirm_address/" + UUID.randomUUID(), PRIYA, EMAIL);
      }
      var start = new CyclicBarrier(2);
      var sent = new ArrayList<Future<Integer>>();
      try (var both = Executors.newFixedThreadPool(2)) {
        for (int server = 0; server < 2; server++) {
          sent.add(
              both.submit(
                  () -> {
                    start.await();
                    return jobWith(this::deliver).run();
                  }));
        }
      }
      byBoth[0] += sent.get(0).get();
      byBoth[1] += sent.get(1).get();

      assertThat(inbox).as("after round %d", round).hasSize(10 * (round + 1));
    }

    assertThat(byBoth).as("both servers had a part in it").doesNotContain(0);
    assertThat(rows())
        .allSatisfy(row -> assertThat(row).containsEntry("status", "SENT"))
        .extracting(row -> row.get("provider_message_id"))
        .doesNotHaveDuplicates();
  }

  @Test
  void nothingInTheDatabaseIsHeldWhileAnEmailIsBeingSent() {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    jobWith(
            email -> {
              assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
              assertThat(
                      database.queryForList(
                          "SELECT id FROM notification.email_outbox FOR UPDATE NOWAIT"))
                  .as("the row is not locked")
                  .hasSize(1);
              return deliver(email);
            })
        .run();

    assertThat(inbox).hasSize(1);
  }

  @Test
  void anEmailWrittenWithAnotherKeyWaitsUntilTheKeyIsBack(CapturedOutput output) {
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);

    new SendEmails(
            outbox,
            new Suppressions(client, clock),
            settingsWithKey("another-key-of-more-than-32-characters"),
            this::deliver)
        .run();
    assertThat(inbox).isEmpty();
    assertThat(Logs.withEvent(output, "email_failed"))
        .singleElement()
        .satisfies(
            line ->
                assertThat(line.path("reason").asString()).isEqualTo("written with another key"));

    clock.advance(Duration.ofMinutes(1));
    assertThat(jobWith(this::deliver).run()).isEqualTo(1);
  }

  @Test
  void emailsThatWaitTooLongAreReported(CapturedOutput output) {
    var watch = new EmailBacklog(outbox, clock);
    notification.send("identity.confirm_address/1", PRIYA, EMAIL);
    clock.advance(Duration.ofMinutes(3));
    notification.send("identity.confirm_address/2", PRIYA, EMAIL);

    clock.advance(Duration.ofMinutes(12));
    assertThat(watch.run()).as("after exactly 15 minutes").isZero();
    assertThat(Logs.withEvent(output, "outbox_backlog")).isEmpty();

    clock.advance(Duration.ofMinutes(5));
    assertThat(watch.run()).isEqualTo(2);
    assertThat(Logs.withEvent(output, "outbox_backlog"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("WARN");
              assertThat(line.path("count").asInt()).isEqualTo(2);
              assertThat(line.path("oldestMinutes").asInt()).isEqualTo(20);
            });

    clock.advance(Duration.ofMinutes(1));
    jobWith(this::deliver).run();
    assertThat(watch.run()).isZero();
  }

  @Test
  void recordsAreDeletedAfterThirtyDaysButNeverAnEmailThatWaits() {
    notification.send("identity.confirm_address/sent", PRIYA, EMAIL);
    jobWith(this::deliver).run();
    notification.send("identity.confirm_address/given-up", PRIYA, EMAIL);
    jobWith(refusing(false)).run();
    notification.send("identity.confirm_address/waits", PRIYA, EMAIL);
    var cleanup = new EmailCleanup(outbox);

    clock.advance(Duration.ofDays(30));
    assertThat(cleanup.run()).as("after exactly 30 days").isZero();

    clock.advance(Duration.ofSeconds(1));
    assertThat(cleanup.run()).isEqualTo(2);
    assertThat(onlyRow()).containsEntry("dedupe_key", "identity.confirm_address/waits");
  }

  private SendEmails jobWith(EmailSender sender) {
    return new SendEmails(outbox, new Suppressions(client, clock), settings, sender);
  }

  private String deliver(OutgoingEmail email) {
    inbox.add(email);
    return "made-up-id-" + ids.incrementAndGet();
  }

  private static EmailSender refusing(boolean canWorkLater) {
    return email -> {
      throw new EmailNotSent("400 BadRequestException", canWorkLater);
    };
  }

  private NotificationSettings settingsWithKey(String key) {
    return new NotificationSettings(
        settings.transport(), settings.sender(), new EncryptionKey(key));
  }

  private Map<String, Object> onlyRow() {
    assertThat(rows()).hasSize(1);
    return rows().getFirst();
  }

  private List<Map<String, Object>> rows() {
    return database.queryForList("SELECT * FROM notification.email_outbox ORDER BY created_at");
  }
}
