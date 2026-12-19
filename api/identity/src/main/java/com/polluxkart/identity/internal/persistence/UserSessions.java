package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.api.SignedInUser;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Everybody who is signed in, once for each browser. */
@Repository
public class UserSessions {

  public record UserSession(UUID id, Instant lastUsedAt, SignedInUser user) {}

  private final JdbcClient database;

  UserSessions(JdbcClient database) {
    this.database = database;
  }

  public void add(UserId user, byte[] tokenHash, Instant now) {
    database
        .sql(
            """
            INSERT INTO identity.user_sessions (user_id, token_hash, created_at, last_used_at)
            VALUES (:user, :tokenHash, :now, :now)
            """)
        .param("user", user.value())
        .param("tokenHash", tokenHash)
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
             WHERE s.token_hash = :tokenHash
               AND s.last_used_at > :usedAfter
               AND s.created_at > :createdAfter
               AND u.status = 'ACTIVE'
            """)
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
