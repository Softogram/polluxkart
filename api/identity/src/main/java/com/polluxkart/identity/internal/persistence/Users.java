package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.IdentityErrorCode;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Everybody with an account. A deleted one (#167) keeps its row, with nothing in it but its number and its dates: no
 * query here finds it, and the database lets nothing change it.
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
      """
      SELECT id, email, name, password_hash, role, status FROM identity.users
       WHERE status <> 'DELETED' AND\s""";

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

  /**
   * Whoever was linked to it before can no longer open this account with Google. Returns nothing when the account
   * was deleted in the meantime.
   */
  public Optional<Account> linkToGoogle(EmailAddress email, String subject) {
    return database
        .sql(
            """
            UPDATE identity.users SET google_subject = :subject WHERE email = cast(:email AS citext)
            RETURNING id, email, name, password_hash, role, status
            """)
        .param("subject", subject)
        .param("email", email.value())
        .query(Users::account)
        .optional();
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
        .sql(
            """
            SELECT id, coalesce(name, email::text) AS name FROM identity.users
             WHERE id = ANY (:ids) AND status <> 'DELETED'
            """)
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

  /** Returns nothing when the account is deleted. For whatever may come after that, such as a listener. */
  public Optional<Account> findAccount(UserId id) {
    return database.sql(ACCOUNT + "id = :id").param("id", id.value()).query(Users::account).optional();
  }

  /**
   * Of somebody who is signed in.
   *
   * @throws ServiceException {@code account_deleted} when they deleted it while this request was under way
   */
  public Account account(UserId id) {
    return findAccount(id).orElseThrow(() -> isDeleted(id));
  }

  public static ServiceException isDeleted(UserId id) {
    return new ServiceException(IdentityErrorCode.ACCOUNT_DELETED, "account " + id.value() + " is deleted");
  }

  /** Holds the account until the transaction ends, also against new rows that name it. Nothing when it is deleted. */
  public Optional<Account> holdForDeletion(UserId id) {
    return database
        .sql(ACCOUNT + "id = :id FOR UPDATE")
        .param("id", id.value())
        .query(Users::account)
        .optional();
  }

  /**
   * Leaves the number and the dates. The database deletes what hangs on the account in the same moment: its sessions,
   * links, addresses, consents and the key of an app for codes.
   *
   * @param at the moment of the deletion, the same as its event's, so that what the event's listeners write names the
   *     moment that the row keeps
   */
  public void delete(UserId id, Instant at) {
    database
        .sql(
            """
            UPDATE identity.users
               SET status = 'DELETED', deleted_at = :now,
                   email = NULL, name = NULL, password_hash = NULL, google_subject = NULL
             WHERE id = :id
            """)
        .param("now", Timestamp.from(at))
        .param("id", id.value())
        .update();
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

  /**
   * What an admin sees of an account. It never holds the password, the number at Google or the key of an
   * app: a list once leaked every password, because it removed a field that had another name.
   *
   * @param status ACTIVE, or DISABLED when nobody can sign in with it
   * @param hasPassword false for somebody who only ever signed in with Google
   * @param hasAuthenticator whether an admin's app for codes was set up and used once
   */
  public record Described(
      UUID id,
      String email,
      @Nullable String name,
      Role role,
      String status,
      Instant joinedAt,
      boolean hasPassword,
      boolean hasGoogle,
      boolean hasAuthenticator) {}

  private static final String DESCRIBED =
      """
      SELECT u.id, u.email::text AS email, u.name, u.role, u.status, u.created_at,
             u.password_hash IS NOT NULL AS has_password,
             u.google_subject IS NOT NULL AS has_google,
             EXISTS (SELECT FROM identity.authenticators a
                      WHERE a.user_id = u.id AND a.last_step IS NOT NULL) AS has_authenticator
        FROM identity.users u
      """;

  /**
   * What an admin looks for: a part of the address or of the name, in any letters, and the role and status.
   * The text is compared as it is, so % and _ mean themselves.
   */
  private static final String MATCHES =
      """
       WHERE u.status <> 'DELETED'
         AND (cast(:text AS text) IS NULL
              OR strpos(lower(u.email::text || ' ' || coalesce(u.name, '')), lower(:text)) > 0)
         AND (cast(:role AS text) IS NULL OR u.role = :role)
         AND (cast(:status AS text) IS NULL OR u.status = :status)
      """;

  /** The newest first. */
  public List<Described> search(
      @Nullable String text, @Nullable Role role, @Nullable String status, int size, long skipped) {
    return matching(
            DESCRIBED + MATCHES + " ORDER BY u.created_at DESC, u.id DESC LIMIT :size OFFSET :skipped",
            text,
            role,
            status)
        .param("size", size)
        .param("skipped", skipped)
        .query(Users::described)
        .list();
  }

  public long count(@Nullable String text, @Nullable Role role, @Nullable String status) {
    return matching("SELECT count(*) FROM identity.users u" + MATCHES, text, role, status)
        .query(Long.class)
        .single();
  }

  public Optional<Described> describe(UUID id) {
    return database
        .sql(DESCRIBED + " WHERE u.id = :id AND u.status <> 'DELETED'")
        .param("id", id)
        .query(Users::described)
        .optional();
  }

  /**
   * Only of a shopper's account: an admin's is changed on the server. Returns false when nothing changed,
   * also when there is no such shopper, or no longer.
   */
  public boolean changeStatusOfShopper(UUID id, String status) {
    return database
            .sql(
                """
                UPDATE identity.users SET status = :status
                 WHERE id = :id AND role = 'CUSTOMER' AND status NOT IN (:status, 'DELETED')
                """)
            .param("status", status)
            .param("id", id)
            .update()
        == 1;
  }

  private JdbcClient.StatementSpec matching(
      String sql, @Nullable String text, @Nullable Role role, @Nullable String status) {
    return database
        .sql(sql)
        .param("text", text)
        .param("role", role == null ? null : role.name())
        .param("status", status);
  }

  private static Described described(ResultSet row, int number) throws SQLException {
    return new Described(
        row.getObject("id", UUID.class),
        row.getString("email"),
        row.getString("name"),
        Role.valueOf(row.getString("role")),
        row.getString("status"),
        row.getTimestamp("created_at").toInstant(),
        row.getBoolean("has_password"),
        row.getBoolean("has_google"),
        row.getBoolean("has_authenticator"));
  }

  /** Returns false when they were one already. */
  public boolean makeAdmin(UserId id) {
    return database
            .sql("UPDATE identity.users SET role = 'ADMIN' WHERE id = :id AND role <> 'ADMIN'")
            .param("id", id.value())
            .update()
        == 1;
  }

  /** Returns false when they were no admin. */
  public boolean makeShopper(UserId id) {
    return database
            .sql("UPDATE identity.users SET role = 'CUSTOMER' WHERE id = :id AND role = 'ADMIN'")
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
