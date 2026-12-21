package com.polluxkart.identity.internal.persistence;

import com.polluxkart.shared.EmailAddress;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** People who filled in the form and have not yet used the link. */
@Repository
public class Registrations {

  /** With what the form said besides: when it was sent, the version of the texts then, and the box for offers. */
  public record Registration(
      UUID id,
      EmailAddress email,
      String passwordHash,
      Instant askedAt,
      String policyVersion,
      boolean marketingEmails) {}

  private final JdbcClient database;
  private final Clock clock;

  Registrations(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  public UUID add(
      EmailAddress email,
      String passwordHash,
      byte[] tokenHash,
      Instant expiresAt,
      String policyVersion,
      boolean marketingEmails) {
    return database
        .sql(
            """
            INSERT INTO identity.registrations
                   (email, password_hash, token_hash, expires_at, asked_at, policy_version, marketing_emails)
            VALUES (:email, :passwordHash, :tokenHash, :expiresAt, :now, :version, :marketing)
            RETURNING id
            """)
        .param("email", email.value())
        .param("passwordHash", passwordHash)
        .param("tokenHash", tokenHash)
        .param("expiresAt", Timestamp.from(expiresAt))
        .param("now", now())
        .param("version", policyVersion)
        .param("marketing", marketingEmails)
        .query(UUID.class)
        .single();
  }

  /** Finds only one whose link still works. */
  public Optional<Registration> find(byte[] tokenHash) {
    return database
        .sql(
            """
            SELECT id, email, password_hash, asked_at, policy_version, marketing_emails
              FROM identity.registrations
             WHERE token_hash = :tokenHash AND expires_at > :now
            """)
        .param("tokenHash", tokenHash)
        .param("now", now())
        .query(
            (row, number) ->
                new Registration(
                    row.getObject("id", UUID.class),
                    new EmailAddress(row.getString("email")),
                    row.getString("password_hash"),
                    row.getTimestamp("asked_at").toInstant(),
                    row.getString("policy_version"),
                    row.getBoolean("marketing_emails")))
        .optional();
  }

  public void deleteAllOf(EmailAddress email) {
    database
        .sql("DELETE FROM identity.registrations WHERE email = cast(:email AS citext)")
        .param("email", email.value())
        .update();
  }

  public int deleteExpired() {
    return database
        .sql("DELETE FROM identity.registrations WHERE expires_at <= :now")
        .param("now", now())
        .update();
  }

  private Timestamp now() {
    return Timestamp.from(clock.instant());
  }
}
