package com.polluxkart.identity.internal.persistence;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Everybody with an account.
 *
 * <p>An address in a query needs {@code cast(... AS citext)}. Without it, PostgreSQL quietly compares
 * capitals too, and Priya@example.com would be somebody else than priya@example.com.
 */
@Repository
public class Users {

  private final JdbcClient database;
  private final Clock clock;

  Users(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  /** Returns nothing when the address has an account already. */
  public Optional<UserId> add(EmailAddress email, String passwordHash) {
    return database
        .sql(
            """
            INSERT INTO identity.users (email, password_hash, created_at)
            VALUES (:email, :passwordHash, :now)
            ON CONFLICT (email) DO NOTHING
            RETURNING id
            """)
        .param("email", email.value())
        .param("passwordHash", passwordHash)
        .param("now", Timestamp.from(clock.instant()))
        .query(UUID.class)
        .optional()
        .map(UserId::new);
  }

  public Optional<UserId> find(EmailAddress email) {
    return database
        .sql("SELECT id FROM identity.users WHERE email = cast(:email AS citext)")
        .param("email", email.value())
        .query(UUID.class)
        .optional()
        .map(UserId::new);
  }
}
