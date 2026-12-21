package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Described;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The accounts, as admins see them to help a shopper. An admin can close a shopper's account and open it
 * again, and changes nothing of an admin's: that is done on the server, so that one stolen session cannot
 * shut the other admins out.
 */
@Service
public class AccountsAdmin {

  /** Whether somebody can sign in with the account. */
  public enum Status {
    ACTIVE,
    DISABLED
  }

  /**
   * What an admin sees. It has no field for a password, the number at Google or an app's key, and a test
   * names each field that it has.
   *
   * @param hasPassword false for somebody who only ever signed in with Google
   * @param hasAuthenticator whether an admin's app for codes was set up. Always false for a shopper
   */
  public record Account(
      UUID id,
      String email,
      @Nullable String name,
      Role role,
      Status status,
      Instant joinedAt,
      boolean hasPassword,
      boolean hasGoogle,
      boolean hasAuthenticator) {

    static Account of(Described described) {
      return new Account(
          described.id(),
          described.email(),
          described.name(),
          described.role(),
          Status.valueOf(described.status()),
          described.joinedAt(),
          described.hasPassword(),
          described.hasGoogle(),
          described.hasAuthenticator());
    }
  }

  /** @param text a part of the email address or of the name */
  public record Search(@Nullable String text, @Nullable Role role, @Nullable Status status) {}

  public record Found(List<Account> items, long total) {}

  private final Users users;
  private final Sessions sessions;
  private final AuditTrail audit;

  AccountsAdmin(Users users, Sessions sessions, AuditTrail audit) {
    this.users = users;
    this.sessions = sessions;
    this.audit = audit;
  }

  /** The newest first. @param page counts from 1 */
  @Transactional(readOnly = true)
  public Found search(Search search, int page, int size) {
    String status = search.status() == null ? null : search.status().name();
    return new Found(
        users.search(search.text(), search.role(), status, size, (page - 1L) * size).stream()
            .map(Account::of)
            .toList(),
        users.count(search.text(), search.role(), status));
  }

  public Account read(UUID id) {
    return users.describe(id).map(Account::of).orElseThrow(() -> notFound(id));
  }

  /**
   * Closes a shopper's account or opens it again. Closing signs them out everywhere at once, and opening
   * signs nobody in. A change to what it is already changes nothing and writes nothing down.
   */
  @Transactional
  public void changeStatus(UserId admin, UUID id, Status status) {
    if (!users.changeStatusOfShopper(id, status.name())) {
      Account account = read(id);
      if (account.role() != Role.CUSTOMER) {
        throw new ServiceException(IdentityErrorCode.ACCOUNT_IS_ADMIN, "account " + id);
      }
      return;
    }
    var user = new UserId(id);
    Status before = status == Status.ACTIVE ? Status.DISABLED : Status.ACTIVE;
    if (status == Status.DISABLED) {
      sessions.endAll(user);
    }
    audit.adminDid(
        admin,
        status == Status.DISABLED ? AuditedAction.USER_DISABLED : AuditedAction.USER_ENABLED,
        user,
        new Change(AuditedField.USER_STATUS, before.name(), status.name()));
  }

  private static ServiceException notFound(UUID id) {
    return new ServiceException(IdentityErrorCode.ACCOUNT_NOT_FOUND, "account " + id);
  }
}
