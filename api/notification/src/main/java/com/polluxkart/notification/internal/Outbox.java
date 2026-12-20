package com.polluxkart.notification.internal;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The table of emails. Each method is one statement, so nothing here leaves a transaction open while an
 * email is being sent.
 */
@Component
class Outbox {

  /** An email that this server may try to send now. */
  record Claimed(UUID id, String key, String template, byte[] content, int attempt) {}

  record Backlog(int emails, Instant oldest) {}

  private final JdbcClient database;
  private final Clock clock;

  Outbox(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  /** Returns the id of the new email, or nothing when there is already one with this key. */
  Optional<UUID> add(String key, String template, byte[] content) {
    return database
        .sql(
            """
            INSERT INTO notification.email_outbox (dedupe_key, template, content, next_attempt_at, created_at)
            VALUES (:key, :template, :content, :now, :now)
            ON CONFLICT (dedupe_key) DO NOTHING
            RETURNING id
            """)
        .param("key", key)
        .param("template", template)
        .param("content", content)
        .param("now", now())
        .query(UUID.class)
        .optional();
  }

  /**
   * Takes the email that has waited longest. It also sets the time of the next try, before this one has
   * begun: after 1, 2, 4 and so on up to 60 minutes. So a server that dies now has nothing to give back,
   * and no other server takes the same email in the meantime.
   */
  Optional<Claimed> claim() {
    return database
        .sql(
            """
            UPDATE notification.email_outbox
               SET attempts = attempts + 1,
                   next_attempt_at = cast(:now AS timestamptz)
                                     + least(power(2, attempts), 60) * interval '1 minute'
             WHERE id = (SELECT id FROM notification.email_outbox
                          WHERE status = 'PENDING' AND next_attempt_at <= :now
                          ORDER BY next_attempt_at
                          LIMIT 1
                          FOR UPDATE SKIP LOCKED)
            RETURNING id, dedupe_key, template, content, attempts
            """)
        .param("now", now())
        .query(
            (row, number) ->
                new Claimed(
                    row.getObject("id", UUID.class),
                    row.getString("dedupe_key"),
                    row.getString("template"),
                    row.getBytes("content"),
                    row.getInt("attempts")))
        .optional();
  }

  /** Also erases the address and the text. */
  void markSent(UUID id, String providerMessageId) {
    database
        .sql(
            """
            UPDATE notification.email_outbox
               SET status = 'SENT', content = NULL, provider_message_id = :providerMessageId
             WHERE id = :id
            """)
        .param("providerMessageId", providerMessageId)
        .param("id", id)
        .update();
  }

  /** Nobody may have this email, so its address and its text are erased as well. */
  void suppress(UUID id) {
    database
        .sql(
            """
            UPDATE notification.email_outbox SET status = 'SUPPRESSED', content = NULL WHERE id = :id
            """)
        .param("id", id)
        .update();
  }

  /** The key of an email that was sent, by the name that the mail service gave to it. */
  Optional<String> keyOf(String providerMessageId) {
    return database
        .sql("SELECT dedupe_key FROM notification.email_outbox WHERE provider_message_id = :id")
        .param("id", providerMessageId)
        .query(String.class)
        .optional();
  }

  /** Keeps the address and the text, so that a person can have it sent after all. */
  void giveUp(UUID id) {
    database
        .sql("UPDATE notification.email_outbox SET status = 'FAILED' WHERE id = :id")
        .param("id", id)
        .update();
  }

  Optional<Backlog> waitingLongerThan(Duration time) {
    return database
        .sql(
            """
            SELECT count(*) AS emails, min(created_at) AS oldest FROM notification.email_outbox
             WHERE status = 'PENDING' AND created_at < :before
            HAVING count(*) > 0
            """)
        .param("before", Timestamp.from(clock.instant().minus(time)))
        .query(
            (row, number) ->
                new Backlog(row.getInt("emails"), row.getTimestamp("oldest").toInstant()))
        .optional();
  }

  int deleteOlderThan(Duration time) {
    return database
        .sql(
            """
            DELETE FROM notification.email_outbox WHERE status <> 'PENDING' AND created_at < :before
            """)
        .param("before", Timestamp.from(clock.instant().minus(time)))
        .update();
  }

  private Timestamp now() {
    return Timestamp.from(clock.instant());
  }
}
