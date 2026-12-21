package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.ConsentPurpose;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What each shopper agreed to. A row is one "yes" from its start to its end, and the database lets the shop
 * write only that end. Each query asks for the user, so nobody reaches the records of somebody else.
 */
@Repository
public class Consents {

  /** One "yes". Its end is null while it holds. */
  public record Consent(
      ConsentPurpose purpose, String policyVersion, Instant grantedAt, @Nullable Instant withdrawnAt) {}

  private final JdbcClient database;

  Consents(JdbcClient database) {
    this.database = database;
  }

  /** Returns false when a yes of this purpose holds already, also one written at the same moment. */
  public boolean grant(UserId user, ConsentPurpose purpose, String policyVersion, Instant at) {
    return database
            .sql(
                """
                INSERT INTO identity.consents (user_id, purpose, policy_version, granted_at)
                VALUES (:user, :purpose, :version, :at)
                ON CONFLICT (user_id, purpose) WHERE withdrawn_at IS NULL DO NOTHING
                """)
            .param("user", user.value())
            .param("purpose", purpose.name())
            .param("version", policyVersion)
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }

  /** Returns false when no yes of this purpose holds. */
  public boolean withdraw(UserId user, ConsentPurpose purpose, Instant at) {
    return database
            .sql(
                """
                UPDATE identity.consents SET withdrawn_at = greatest(:at, granted_at)
                 WHERE user_id = :user AND purpose = :purpose AND withdrawn_at IS NULL
                """)
            .param("user", user.value())
            .param("purpose", purpose.name())
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }

  /** Every record of the shopper, the oldest first. */
  public List<Consent> of(UserId user) {
    return database
        .sql(
            """
            SELECT purpose, policy_version, granted_at, withdrawn_at FROM identity.consents
             WHERE user_id = :user ORDER BY granted_at, id
            """)
        .param("user", user.value())
        .query(
            (row, number) -> {
              Timestamp withdrawn = row.getTimestamp("withdrawn_at");
              return new Consent(
                  ConsentPurpose.valueOf(row.getString("purpose")),
                  row.getString("policy_version"),
                  row.getTimestamp("granted_at").toInstant(),
                  withdrawn == null ? null : withdrawn.toInstant());
            })
        .list();
  }

  public boolean holds(UserId user, ConsentPurpose purpose) {
    return database
        .sql(
            """
            SELECT EXISTS (SELECT FROM identity.consents
                            WHERE user_id = :user AND purpose = :purpose AND withdrawn_at IS NULL)
            """)
        .param("user", user.value())
        .param("purpose", purpose.name())
        .query(Boolean.class)
        .single();
  }
}
