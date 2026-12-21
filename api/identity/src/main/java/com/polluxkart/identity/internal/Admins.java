package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.identity.api.AdminOutcome;
import com.polluxkart.identity.api.AdminsApi;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.persistence.Authenticators;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Admins implements AdminsApi {

  private final Users users;
  private final Authenticators authenticators;
  private final Sessions sessions;
  private final AuditTrail audit;

  Admins(Users users, Authenticators authenticators, Sessions sessions, AuditTrail audit) {
    this.users = users;
    this.authenticators = authenticators;
    this.sessions = sessions;
    this.audit = audit;
  }

  @Override
  @Transactional
  public AdminOutcome makeAdmin(EmailAddress email) {
    UserId user = find(email);
    if (user == null) {
      return AdminOutcome.NO_ACCOUNT;
    }
    if (!users.makeAdmin(user)) {
      return AdminOutcome.NOTHING_TO_DO;
    }
    // A phone that was lost as a shopper's must not open the admin area.
    sessions.endAll(user);
    audit.operatorDid(
        AuditedAction.USER_MADE_ADMIN,
        user,
        new Change(AuditedField.USER_ROLE, Role.CUSTOMER.name(), Role.ADMIN.name()));
    return AdminOutcome.DONE;
  }

  @Override
  @Transactional
  public AdminOutcome removeAdmin(EmailAddress email) {
    // Also when the account is disabled: taking a right away is always safe.
    UserId user = users.findAccount(email).map(Account::id).orElse(null);
    if (user == null) {
      return AdminOutcome.NO_ACCOUNT;
    }
    if (!users.makeShopper(user)) {
      return AdminOutcome.NOTHING_TO_DO;
    }
    sessions.endAll(user);
    authenticators.delete(user);
    audit.operatorDid(
        AuditedAction.USER_ADMIN_REMOVED,
        user,
        new Change(AuditedField.USER_ROLE, Role.ADMIN.name(), Role.CUSTOMER.name()));
    return AdminOutcome.DONE;
  }

  @Override
  @Transactional
  public AdminOutcome forgetAuthenticator(EmailAddress email) {
    UserId user = find(email);
    if (user == null) {
      return AdminOutcome.NO_ACCOUNT;
    }
    if (!authenticators.delete(user)) {
      return AdminOutcome.NOTHING_TO_DO;
    }
    sessions.endAll(user);
    audit.operatorDid(AuditedAction.USER_AUTHENTICATOR_REMOVED, user);
    return AdminOutcome.DONE;
  }

  private @Nullable UserId find(EmailAddress email) {
    return users.findAccount(email).filter(Account::active).map(Account::id).orElse(null);
  }
}
