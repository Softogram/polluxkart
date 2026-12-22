package com.polluxkart.identity.internal.persistence;

import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Links with which somebody chooses a new password. */
@Repository
public class ResetLinks {

  private final JdbcClient database;
  private final Clock clock;

  ResetLinks(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  public UUID add(UserId user, byte[] tokenHash, Instant expiresAt) {
    return database
        .sql(
            """
            INSERT INTO identity.password_resets (user_id, token_hash, expires_at)
            VALUES (:user, :tokenHash, :expiresAt)
            RETURNING id
            """)
        .param("user", user.value())
        .param("tokenHash", tokenHash)
        .param("expiresAt", Timestamp.from(expiresAt))
        .query(UUID.class)
        .single();
  }

  /** Finds only one that still works. */
  public Optional<UserId> userOf(byte[] tokenHash) {
    return database
        .sql(
            """
            SELECT user_id FROM identity.password_resets
             WHERE token_hash = :tokenHash AND expires_at > :now
            """)
        .param("tokenHash", tokenHash)
        .param("now", now())
        .query(UUID.class)
        .optional()
        .map(UserId::new);
  }

  /** Returns false when it was used in the meantime. */
  public boolean use(byte[] tokenHash) {
    return database
            .sql("DELETE FROM identity.password_resets WHERE token_hash = :tokenHash")
            .param("tokenHash", tokenHash)
            .update()
        == 1;
  }

  public void deleteAllOf(UserId user) {
    database
        .sql("DELETE FROM identity.password_resets WHERE user_id = :user")
        .param("user", user.value())
        .update();
  }

  public int deleteExpired() {
    return database
        .sql("DELETE FROM identity.password_resets WHERE expires_at <= :now")
        .param("now", now())
        .update();
  }

  private Timestamp now() {
    return Timestamp.from(clock.instant());
  }

  /** When each link of the user that still works stops working, the first first. Never the hash. */
  public List<Instant> openOf(UserId user) {
    return database
        .sql(
            """
            SELECT expires_at FROM identity.password_resets
             WHERE user_id = :user AND expires_at > :now ORDER BY expires_at, id
            """)
        .param("user", user.value())
        .param("now", Timestamp.from(clock.instant()))
        .query((row, number) -> row.getTimestamp("expires_at").toInstant())
        .list();
  }
}
