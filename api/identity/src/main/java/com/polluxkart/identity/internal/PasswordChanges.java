package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.PasswordChanged;
import com.polluxkart.identity.api.PasswordResetAsked;
import com.polluxkart.identity.internal.persistence.ResetLinks;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How somebody gets another password: with the one that they have, or with a link that we send to the
 * address of the account. The link shows that they read its emails, which is all that we ever knew about
 * them.
 */
@Service
public class PasswordChanges {

  static final Limit ASKED_PER_EMAIL =
      new Limit("password_resets_per_email", 3, Duration.ofHours(1));

  static final Limit ASKED_PER_CONNECTION =
      new Limit("password_resets_per_connection", 20, Duration.ofHours(1));

  /** Each takes 19 MB of memory for a moment, also when the same link is sent many times at once. */
  static final Limit CHOSEN_PER_CONNECTION =
      new Limit("new_passwords_per_connection", 100, Duration.ofMinutes(15));

  /** Somebody who finds a browser signed in must not be able to find out the password. */
  static final Limit CHANGES_PER_USER =
      new Limit("password_changes_per_user", 10, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(PasswordChanges.class);

  private final Users users;
  private final ResetLinks links;
  private final Sessions sessions;
  private final Passwords passwords;
  private final RateLimiter limiter;
  private final AuditTrail audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  PasswordChanges(
      Users users,
      ResetLinks links,
      Sessions sessions,
      Passwords passwords,
      RateLimiter limiter,
      AuditTrail audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.users = users;
    this.links = links;
    this.sessions = sessions;
    this.passwords = passwords;
    this.limiter = limiter;
    this.audit = audit;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * The caller learns nothing about whether the address has an account, not even from the time it took.
   * {@link SecurityEmails} makes the link and writes the email once the caller has the answer.
   */
  public void askForLink(EmailAddress email) {
    limiter.countConnection(ASKED_PER_CONNECTION);
    limiter.count(ASKED_PER_EMAIL, email.value().toLowerCase(Locale.ROOT));
    UserId user =
        users.findAccount(email).filter(Account::active).map(Account::id).orElse(null);
    transaction.executeWithoutResult(status -> events.publishEvent(new PasswordResetAsked(user)));
  }

  public void changeWithLink(Token link, Secret password) {
    limiter.countConnection(CHOSEN_PER_CONNECTION);
    UserId user = links.userOf(link.hash()).orElseThrow(PasswordChanges::linkIsOver);
    passwords.refuseIfEasyToGuess(password, users.account(user).email());
    String passwordHash = passwords.hash(password);
    transaction.executeWithoutResult(
        status -> {
          // First of all, because a second link of the same user waits here for the first one.
          users.changePasswordAndUnlink(user, passwordHash);
          if (!links.use(link.hash())) {
            throw linkIsOver();
          }
          audit.strangerDid(AuditedAction.USER_PASSWORD_RESET, user);
          endWhatTheOldOneOpened(user);
        });
    LOG.atInfo()
        .addKeyValue("event", "password_reset")
        .addKeyValue("userId", user.value())
        .log("password changed with a link");
  }

  /** The caller is signed out too, and needs a new session. */
  public void change(UserId user, Secret current, Secret password) {
    Account account = mustKnow(user, current);
    passwords.refuseIfEasyToGuess(password, account.email());
    String passwordHash = passwords.hash(password);
    transaction.executeWithoutResult(
        status -> {
          // Whoever was first has changed it since we looked, perhaps to lock this one out.
          if (!users.changePassword(user, account.passwordHash(), passwordHash)) {
            throw notTheCurrentOne(user);
          }
          audit.ownerDid(AuditedAction.USER_PASSWORD_CHANGED, user);
          endWhatTheOldOneOpened(user);
        });
    LOG.atInfo()
        .addKeyValue("event", "password_changed")
        .addKeyValue("userId", user.value())
        .log("password changed");
  }

  /**
   * For whatever asks a signed-in person for the password again. All of it counts together, so that nobody gets more
   * guesses by going from one page to the next.
   *
   * @param current null when they typed nothing
   */
  Account mustKnow(UserId user, @Nullable Secret current) {
    limiter.count(CHANGES_PER_USER, user.value().toString());
    Account account = users.account(user);
    if (current == null || !passwords.matches(current, account.passwordHash())) {
      throw notTheCurrentOne(user);
    }
    return account;
  }

  /** Somebody else may have known the old password. */
  private void endWhatTheOldOneOpened(UserId user) {
    links.deleteAllOf(user);
    sessions.endAll(user);
    events.publishEvent(new PasswordChanged(user, clock.instant()));
  }

  private static ServiceException notTheCurrentOne(UserId user) {
    return new ServiceException(
        IdentityErrorCode.WRONG_CURRENT_PASSWORD, "not the current password of user " + user.value());
  }

  private static ServiceException linkIsOver() {
    return new ServiceException(
        IdentityErrorCode.LINK_EXPIRED, "no link to a new password with this secret");
  }
}
