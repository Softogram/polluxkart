package com.polluxkart.identity.internal.persistence;

import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The apps that show the codes, at most one for each admin. */
@Repository
public class Authenticators {

  /**
   * @param key encrypted
   * @param lastStep null until the first code was right
   */
  public record Authenticator(byte[] key, @Nullable Long lastStep) {

    public boolean isSetUp() {
      return lastStep != null;
    }
  }

  private final JdbcClient database;

  Authenticators(JdbcClient database) {
    this.database = database;
  }

  /** Takes the place of one that was begun and never finished. Returns false when one is set up. */
  public boolean begin(UserId user, byte[] key, Instant now) {
    return database
            .sql(
                """
                INSERT INTO identity.authenticators AS old (user_id, app_key, created_at)
                VALUES (:user, :key, :now)
                ON CONFLICT (user_id) DO UPDATE
                   SET app_key = excluded.app_key, created_at = excluded.created_at
                 WHERE old.last_step IS NULL
                """)
            .param("user", user.value())
            .param("key", key)
            .param("now", Timestamp.from(now))
            .update()
        == 1;
  }

  public Optional<Authenticator> find(UserId user) {
    return database
        .sql("SELECT app_key, last_step FROM identity.authenticators WHERE user_id = :user")
        .param("user", user.value())
        .query(
            (row, number) ->
                new Authenticator(
                    row.getBytes("app_key"), row.getObject("last_step", Long.class)))
        .optional();
  }

  /** Returns false when this code or a later one was used already, or the app is another one by now. */
  public boolean use(UserId user, byte[] key, long step) {
    return database
            .sql(
                """
                UPDATE identity.authenticators SET last_step = :step
                 WHERE user_id = :user AND app_key = :key AND (last_step IS NULL OR last_step < :step)
                """)
            .param("step", step)
            .param("user", user.value())
            .param("key", key)
            .update()
        == 1;
  }

  /** Returns whether there was one. */
  public boolean delete(UserId user) {
    return database
            .sql("DELETE FROM identity.authenticators WHERE user_id = :user")
            .param("user", user.value())
            .update()
        == 1;
  }

  /** Since when the admin's app shows the codes, once its first code was right. Never its key. */
  public Optional<Instant> setUpSince(UserId user) {
    return database
        .sql(
            """
            SELECT created_at FROM identity.authenticators
             WHERE user_id = :user AND last_step IS NOT NULL
            """)
        .param("user", user.value())
        .query((row, number) -> row.getTimestamp("created_at").toInstant())
        .optional();
  }
}
