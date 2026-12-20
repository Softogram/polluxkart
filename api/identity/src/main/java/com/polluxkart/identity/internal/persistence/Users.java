package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.Role;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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

  /** Somebody who only ever signed in with Google has no password. */
  public record Account(
      UserId id,
      EmailAddress email,
      @Nullable String name,
      @Nullable String passwordHash,
      Role role,
      boolean active) {}

  private static final String ACCOUNT =
      "SELECT id, email, name, password_hash, role, status FROM identity.users WHERE ";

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

  /** Returns nothing when the address or this person at Google has an account already. */
  public Optional<UserId> addFromGoogle(EmailAddress email, String subject) {
    return database
        .sql(
            """
            INSERT INTO identity.users (email, google_subject, created_at)
            VALUES (:email, :subject, :now)
            ON CONFLICT DO NOTHING
            RETURNING id
            """)
        .param("email", email.value())
        .param("subject", subject)
        .param("now", Timestamp.from(clock.instant()))
        .query(UUID.class)
        .optional()
        .map(UserId::new);
  }

  public Optional<Account> findByGoogle(String subject) {
    return database
        .sql(ACCOUNT + "google_subject = :subject")
        .param("subject", subject)
        .query(Users::account)
        .optional();
  }

  /** Whoever was linked to it before can no longer open this account with Google. */
  public Account linkToGoogle(EmailAddress email, String subject) {
    return database
        .sql(
            """
            UPDATE identity.users SET google_subject = :subject WHERE email = cast(:email AS citext)
            RETURNING id, email, name, password_hash, role, status
            """)
        .param("subject", subject)
        .param("email", email.value())
        .query(Users::account)
        .single();
  }

  /**
   * How a person is called on the pages for admins: the name that they gave, or else their email address.
   *
   * @param id the id of the account
   */
  public record Named(UUID id, String name) {}

  /** Only those that exist. */
  public List<Named> namesOf(Collection<UUID> ids) {
    return database
        .sql("SELECT id, coalesce(name, email::text) AS name FROM identity.users WHERE id = ANY (:ids)")
        .param("ids", ids.toArray(UUID[]::new))
        .query(Named.class)
        .list();
  }

  public Optional<Account> findAccount(EmailAddress email) {
    return database
        .sql(ACCOUNT + "email = cast(:email AS citext)")
        .param("email", email.value())
        .query(Users::account)
        .optional();
  }

  public Account account(UserId id) {
    return database.sql(ACCOUNT + "id = :id").param("id", id.value()).query(Users::account).single();
  }

  /** No name is fine too. */
  public void rename(UserId id, @Nullable String name) {
    database
        .sql("UPDATE identity.users SET name = :name WHERE id = :id")
        .param("name", name)
        .param("id", id.value())
        .update();
  }

  /** Returns false when the old one was changed in the meantime. */
  public boolean changePassword(UserId id, String oldPasswordHash, String passwordHash) {
    return database
            .sql(
                """
                UPDATE identity.users SET password_hash = :passwordHash
                 WHERE id = :id AND password_hash = :oldPasswordHash
                """)
            .param("passwordHash", passwordHash)
            .param("id", id.value())
            .param("oldPasswordHash", oldPasswordHash)
            .update()
        == 1;
  }

  /** For whoever reads the emails of the address. Nobody else can open the account any more. */
  public void changePasswordAndUnlink(UserId id, String passwordHash) {
    database
        .sql(
            """
            UPDATE identity.users SET password_hash = :passwordHash, google_subject = NULL
             WHERE id = :id
            """)
        .param("passwordHash", passwordHash)
        .param("id", id.value())
        .update();
  }

  /** Returns false when they were one already. */
  public boolean makeAdmin(UserId id) {
    return database
            .sql("UPDATE identity.users SET role = 'ADMIN' WHERE id = :id AND role <> 'ADMIN'")
            .param("id", id.value())
            .update()
        == 1;
  }

  private static Account account(ResultSet row, int number) throws SQLException {
    return new Account(
        new UserId(row.getObject("id", UUID.class)),
        new EmailAddress(row.getString("email")),
        row.getString("name"),
        row.getString("password_hash"),
        Role.valueOf(row.getString("role")),
        row.getString("status").equals("ACTIVE"));
  }
}
