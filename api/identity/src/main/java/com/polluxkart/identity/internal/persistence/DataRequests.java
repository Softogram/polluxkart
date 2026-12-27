package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.DataRequestStatus;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Each time a shopper asked for a copy of their data or to be forgotten, and how it was answered. The database lets the shop write
 * only the answer. Each query asks for the user, so nobody reaches the requests of somebody else.
 */
@Repository
public class DataRequests {

  /** @param answeredAt null while it is being made */
  public record Request(
      UUID id, Instant askedAt, @Nullable Instant answeredAt, DataRequestStatus status) {}

  private final JdbcClient database;

  DataRequests(JdbcClient database) {
    this.database = database;
  }

  /**
   * Holds the account's row until the transaction ends, so that two requests of one account take turns. It lets
   * other rows that point to the account be written meanwhile, such as a new address.
   */
  public void holdAccount(UserId user) {
    database
        .sql("SELECT id FROM identity.users WHERE id = :user FOR NO KEY UPDATE")
        .param("user", user.value())
        .query(UUID.class)
        .single();
  }

  /** Copies asked for since then that did not fail, also one that is being made. */
  public int exportsSince(UserId user, Instant since) {
    return database
        .sql(
            """
            SELECT count(*) FROM identity.data_requests
             WHERE user_id = :user AND kind = 'EXPORT' AND asked_at >= :since AND status <> 'FAILED'
            """)
        .param("user", user.value())
        .param("since", Timestamp.from(since))
        .query(Integer.class)
        .single();
  }

  public UUID addExport(UserId user, Instant askedAt) {
    return database
        .sql(
            """
            INSERT INTO identity.data_requests (user_id, kind, status, asked_at)
            VALUES (:user, 'EXPORT', 'STARTED', :at)
            RETURNING id
            """)
        .param("user", user.value())
        .param("at", Timestamp.from(askedAt))
        .query(UUID.class)
        .single();
  }

  /** Asked and done in one moment (#167). It outlives the account, and names nobody. */
  public void addDeletion(UserId user, Instant at) {
    database
        .sql(
            """
            INSERT INTO identity.data_requests (user_id, kind, status, asked_at, answered_at)
            VALUES (:user, 'DELETE', 'DONE', :at, :at)
            """)
        .param("user", user.value())
        .param("at", Timestamp.from(at))
        .update();
  }

  /**
   * Returns false when this user has no such request that is being made. An answer is never before its
   * question, also when the clock went back.
   */
  public boolean answer(UserId user, UUID id, DataRequestStatus status, Instant at) {
    return database
            .sql(
                """
                UPDATE identity.data_requests SET status = :status, answered_at = greatest(:at, asked_at)
                 WHERE id = :id AND user_id = :user AND status = 'STARTED'
                """)
            .param("status", status.name())
            .param("at", Timestamp.from(at))
            .param("id", id)
            .param("user", user.value())
            .update()
        == 1;
  }

  /** Every request of the user, the oldest first. */
  public List<Request> of(UserId user) {
    return database
        .sql(
            """
            SELECT id, asked_at, answered_at, status FROM identity.data_requests
             WHERE user_id = :user ORDER BY asked_at, id
            """)
        .param("user", user.value())
        .query(
            (row, number) -> {
              Timestamp answered = row.getTimestamp("answered_at");
              return new Request(
                  row.getObject("id", UUID.class),
                  row.getTimestamp("asked_at").toInstant(),
                  answered == null ? null : answered.toInstant(),
                  DataRequestStatus.valueOf(row.getString("status")));
            })
        .list();
  }
}
