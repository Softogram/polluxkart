package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.identity.api.ConfirmDeletion;
import com.polluxkart.identity.api.DeletionProof;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.identity.internal.persistence.DataRequests;
import com.polluxkart.identity.internal.persistence.Farewells;
import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ends a shopper's account for good (docs/design/low-level/issue-167-account-deletion.md). The row of the account
 * stays with its number, which orders and invoices name, and says nothing about anybody.
 */
@Service
class AccountDeletion implements AccountDeletionApi {

  /** Enough to read the page after coming back from Google, and too short for whoever finds the browser open later. */
  private static final Duration JUST_NOW = Duration.ofMinutes(10);

  private static final Logger LOG = LoggerFactory.getLogger(AccountDeletion.class);

  private final Users users;
  private final Registrations registrations;
  private final DataRequests requests;
  private final Farewells farewells;
  private final Sessions sessions;
  private final PasswordChanges passwords;
  private final AuditTrail audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  AccountDeletion(
      Users users,
      Registrations registrations,
      DataRequests requests,
      Farewells farewells,
      Sessions sessions,
      PasswordChanges passwords,
      AuditTrail audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.users = users;
    this.registrations = registrations;
    this.requests = requests;
    this.farewells = farewells;
    this.sessions = sessions;
    this.passwords = passwords;
    this.audit = audit;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  @Override
  public DeletionProof proofFor(UserId user, SessionToken session) {
    Account account = shopperOnly(users.account(user));
    if (account.passwordHash() != null) {
      return DeletionProof.PASSWORD;
    }
    return sessions.beganWithin(session, JUST_NOW) ? DeletionProof.NOTHING_MORE : DeletionProof.SIGN_IN_AGAIN;
  }

  @Override
  public void confirm(ConfirmDeletion asked) {
    switch (proofFor(asked.user(), asked.session())) {
      case PASSWORD -> {
        String typed = asked.password();
        passwords.mustKnow(asked.user(), typed == null || typed.isBlank() ? null : new Secret(typed));
      }
      case SIGN_IN_AGAIN ->
          throw new ServiceException(
              IdentityErrorCode.SIGN_IN_AGAIN,
              "user " + asked.user().value() + " has no password, and signed in more than " + JUST_NOW + " ago");
      case NOTHING_MORE -> {}
    }
  }

  @Override
  public void delete(UserId user) {
    boolean deleted =
        Boolean.TRUE.equals(
            transaction.execute(
                status -> {
                  // First of all, so that a second deletion waits here, and so does a new row that names the account.
                  Account account = users.holdForDeletion(user).orElse(null);
                  if (account == null) {
                    return false;
                  }
                  shopperOnly(account);
                  Instant now = clock.instant();
                  registrations.deleteAllOf(account.email());
                  farewells.add(user, account.email(), now);
                  requests.addDeletion(user, now);
                  audit.ownerDid(AuditedAction.USER_DELETED, user);
                  events.publishEvent(new AccountDeleted(user, now));
                  // Last of all, because the database takes nothing new for the account from here on.
                  users.delete(user, now);
                  return true;
                }));
    if (deleted) {
      LOG.atInfo()
          .addKeyValue("event", "account_deleted")
          .addKeyValue("userId", user.value())
          .log("a shopper deleted their account");
    }
  }

  /** The audit log and the codes hang on an admin's account, so somebody at the server takes the right away first. */
  private static Account shopperOnly(Account account) {
    if (account.role() != Role.CUSTOMER) {
      throw new ServiceException(
          IdentityErrorCode.ACCOUNT_IS_ADMIN, "account " + account.id().value() + " is an admin's");
    }
    return account;
  }
}
