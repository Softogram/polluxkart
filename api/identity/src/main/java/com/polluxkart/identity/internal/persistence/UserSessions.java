package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.api.SignedInUser;
import com.polluxkart.identity.internal.Device;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Everybody who is signed in, once for each browser. */
@Repository
public class UserSessions {

  public record UserSession(UUID id, Instant lastUsedAt, SignedInUser user) {}

  private static final String NOT_OVER =
      " s.last_used_at > :usedAfter AND s.created_at > :createdAfter ";

  private final JdbcClient database;

  UserSessions(JdbcClient database) {
    this.database = database;
  }

  public void add(UserId user, byte[] tokenHash, @Nullable String browser, Instant now) {
    database
        .sql(
            """
            INSERT INTO identity.user_sessions
                   (user_id, token_hash, browser, created_at, last_used_at)
            VALUES (:user, :tokenHash, :browser, :now, :now)
            """)
        .param("user", user.value())
        .param("tokenHash", tokenHash)
        .param("browser", browser)
        .param("now", Timestamp.from(now))
        .update();
  }

  /** Reads the account each time, so a disabled one or a new role counts from the next request on. */
  public Optional<UserSession> find(byte[] tokenHash, Instant usedAfter, Instant createdAfter) {
    return database
        .sql(
            """
            SELECT s.id, s.last_used_at, u.id AS user_id, u.role
              FROM identity.user_sessions s
              JOIN identity.users u ON u.id = s.user_id
             WHERE s.token_hash = :tokenHash AND u.status = 'ACTIVE' AND
            """
                + NOT_OVER)
        .param("tokenHash", tokenHash)
        .param("usedAfter", Timestamp.from(usedAfter))
        .param("createdAfter", Timestamp.from(createdAfter))
        .query(
            (row, number) ->
                new UserSession(
                    row.getObject("id", UUID.class),
                    row.getTimestamp("last_used_at").toInstant(),
                    new SignedInUser(
                        new UserId(row.getObject("user_id", UUID.class)),
                        Role.valueOf(row.getString("role")))))
        .optional();
  }

  public void markUsed(UUID id, Instant now) {
    database
        .sql("UPDATE identity.user_sessions SET last_used_at = :now WHERE id = :id")
        .param("now", Timestamp.from(now))
        .param("id", id)
        .update();
  }

  /** The one that asks comes first, and then the one that was used last. */
  public List<Device> ofUser(
      UserId user, byte[] currentTokenHash, Instant usedAfter, Instant createdAfter) {
    return database
        .sql(
            """
            SELECT s.id, s.browser, s.created_at, s.last_used_at, s.token_hash = :current AS current
              FROM identity.user_sessions s
             WHERE s.user_id = :user AND
            """
                + NOT_OVER
                + "ORDER BY current DESC, s.last_used_at DESC, s.id DESC")
        .param("user", user.value())
        .param("current", currentTokenHash)
        .param("usedAfter", Timestamp.from(usedAfter))
        .param("createdAfter", Timestamp.from(createdAfter))
        .query(
            (row, number) ->
                new Device(
                    row.getObject("id", UUID.class),
                    row.getString("browser"),
                    row.getTimestamp("created_at").toInstant(),
                    row.getTimestamp("last_used_at").toInstant(),
                    row.getBoolean("current")))
        .list();
  }

  /** Returns false when this user has no such session, also when somebody else has it. */
  public boolean delete(UserId user, UUID id) {
    return database
            .sql("DELETE FROM identity.user_sessions WHERE id = :id AND user_id = :user")
            .param("id", id)
            .param("user", user.value())
            .update()
        == 1;
  }

  public void deleteAllOf(UserId user) {
    database
        .sql("DELETE FROM identity.user_sessions WHERE user_id = :user")
        .param("user", user.value())
        .update();
  }

  public int deleteOthers(UserId user, byte[] tokenHashToKeep) {
    return database
        .sql("DELETE FROM identity.user_sessions WHERE user_id = :user AND token_hash <> :keep")
        .param("user", user.value())
        .param("keep", tokenHashToKeep)
        .update();
  }

  /** Returns whether there was one. */
  public boolean delete(byte[] tokenHash) {
    return database
            .sql("DELETE FROM identity.user_sessions WHERE token_hash = :tokenHash")
            .param("tokenHash", tokenHash)
            .update()
        == 1;
  }

  public int deleteOver(Instant usedAfter, Instant createdAfter) {
    return database
        .sql(
            """
            DELETE FROM identity.user_sessions
             WHERE last_used_at <= :usedAfter OR created_at <= :createdAfter
            """)
        .param("usedAfter", Timestamp.from(usedAfter))
        .param("createdAfter", Timestamp.from(createdAfter))
        .update();
  }
}
