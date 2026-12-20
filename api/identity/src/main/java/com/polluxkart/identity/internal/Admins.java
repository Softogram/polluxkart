package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.identity.api.AdminOutcome;
import com.polluxkart.identity.api.AdminsApi;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Admins implements AdminsApi {

  private final Users users;
  private final Sessions sessions;
  private final AuditTrail audit;

  Admins(Users users, Sessions sessions, AuditTrail audit) {
    this.users = users;
    this.sessions = sessions;
    this.audit = audit;
  }

  @Override
  @Transactional
  public AdminOutcome makeAdmin(EmailAddress email) {
    Account account = users.findAccount(email).filter(Account::active).orElse(null);
    if (account == null) {
      return AdminOutcome.NO_ACCOUNT;
    }
    UserId user = account.id();
    if (!users.makeAdmin(user)) {
      return AdminOutcome.WAS_ADMIN_ALREADY;
    }
    // A phone that was lost as a shopper's must not open the admin area.
    sessions.endAll(user);
    audit.operatorDid(
        AuditedAction.USER_MADE_ADMIN,
        user,
        new Change(AuditedField.USER_ROLE, Role.CUSTOMER.name(), Role.ADMIN.name()));
    return AdminOutcome.DONE;
  }
}
