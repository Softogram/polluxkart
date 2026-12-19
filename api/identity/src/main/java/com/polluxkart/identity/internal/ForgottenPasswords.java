package com.polluxkart.identity.internal;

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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How somebody who forgot their password gets a new one: with a link that we send to the address of the
 * account. The link shows that they read its emails, which is all that we ever knew about them.
 */
@Service
public class ForgottenPasswords {

  static final Limit ASKED_PER_EMAIL =
      new Limit("password_resets_per_email", 3, Duration.ofHours(1));

  static final Limit ASKED_PER_CONNECTION =
      new Limit("password_resets_per_connection", 20, Duration.ofHours(1));

  /** Each takes 19 MB of memory for a moment, also when the same link is sent many times at once. */
  static final Limit CHOSEN_PER_CONNECTION =
      new Limit("new_passwords_per_connection", 100, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(ForgottenPasswords.class);

  private final Users users;
  private final ResetLinks links;
  private final Sessions sessions;
  private final Passwords passwords;
  private final RateLimiter limiter;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  ForgottenPasswords(
      Users users,
      ResetLinks links,
      Sessions sessions,
      Passwords passwords,
      RateLimiter limiter,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.users = users;
    this.links = links;
    this.sessions = sessions;
    this.passwords = passwords;
    this.limiter = limiter;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * The caller learns nothing about whether the address has an account, not even from the time it took.
   * {@link PasswordEmails} makes the link and writes the email once the caller has the answer.
   */
  public void ask(EmailAddress email) {
    limiter.countConnection(ASKED_PER_CONNECTION);
    limiter.count(ASKED_PER_EMAIL, email.value().toLowerCase(Locale.ROOT));
    UserId user =
        users.findAccount(email).filter(Account::active).map(Account::id).orElse(null);
    transaction.executeWithoutResult(status -> events.publishEvent(new PasswordResetAsked(user)));
  }

  /** Ends every session too, because somebody else may have known the old password. */
  public void choose(Token link, Secret password) {
    limiter.countConnection(CHOSEN_PER_CONNECTION);
    UserId user = links.userOf(link.hash()).orElseThrow(ForgottenPasswords::linkIsOver);
    passwords.refuseIfEasyToGuess(password, users.account(user).email());
    String passwordHash = passwords.hash(password);
    transaction.executeWithoutResult(
        status -> {
          // First of all, because a second link of the same user waits here for the first one.
          users.changePassword(user, passwordHash);
          if (!links.use(link.hash())) {
            throw linkIsOver();
          }
          links.deleteAllOf(user);
          sessions.endAll(user);
          events.publishEvent(new PasswordChanged(user, clock.instant()));
        });
    LOG.atInfo()
        .addKeyValue("event", "password_reset")
        .addKeyValue("userId", user.value())
        .log("password changed with a link");
  }

  private static ServiceException linkIsOver() {
    return new ServiceException(
        IdentityErrorCode.LINK_EXPIRED, "no link to a new password with this secret");
  }
}
