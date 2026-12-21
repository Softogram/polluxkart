package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.UserRegistered;
import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How somebody gets an account. They fill in the form, and nothing exists yet except a note of it. The
 * account begins when they open the link in our email and enter the same password again.
 *
 * <p>The link shows that the address is theirs. The password shows that they are the one who filled in the
 * form. With the link alone, a stranger could enter somebody else's address with a password of their own,
 * wait for that person to open the link, and then share the account with them.
 */
@Service
public class NewAccounts {

  static final Duration LINK_WORKS = Duration.ofHours(24);

  /** Each of these sends an email, perhaps to somebody who never asked for one. */
  static final Limit ASKED_PER_EMAIL = new Limit("registrations_per_email", 3, Duration.ofHours(1));

  static final Limit ASKED_PER_CONNECTION =
      new Limit("registrations_per_connection", 20, Duration.ofHours(1));

  static final Limit PASSWORDS_PER_LINK =
      new Limit("confirmations_per_link", 10, Duration.ofMinutes(15));

  static final Limit PASSWORDS_PER_CONNECTION =
      new Limit("confirmations_per_connection", 100, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(NewAccounts.class);

  private final Users users;
  private final Registrations registrations;
  private final ConsentBook consents;
  private final Passwords passwords;
  private final NotificationApi notification;
  private final RateLimiter limiter;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  NewAccounts(
      Users users,
      Registrations registrations,
      ConsentBook consents,
      Passwords passwords,
      NotificationApi notification,
      RateLimiter limiter,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.users = users;
    this.registrations = registrations;
    this.consents = consents;
    this.passwords = passwords;
    this.notification = notification;
    this.limiter = limiter;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * Sends an email in any case: with a link, or with the news that there is an account already. The caller
   * learns nothing about which of the two it was, not even from the time it took, because the slow part
   * comes before the question.
   *
   * <p>Whoever sends the form agrees to the terms and the privacy policy that stand now. Their choices wait
   * with the link and count only for the account that the link makes. An account that exists keeps its own,
   * because anybody can type somebody else's address.
   *
   * @param marketingEmails true only when they ticked the box for offers and news
   */
  public void ask(EmailAddress email, Secret password, boolean marketingEmails) {
    passwords.refuseIfEasyToGuess(password, email);
    limiter.countConnection(ASKED_PER_CONNECTION);
    limiter.count(ASKED_PER_EMAIL, email.value().toLowerCase(Locale.ROOT));
    String passwordHash = passwords.hash(password);

    Optional<Account> owner = users.findAccount(email);
    if (owner.isPresent()) {
      notification.send(
          "identity.already_registered/" + UUID.randomUUID(), email, new AlreadyRegisteredEmail());
      LOG.atInfo()
          .addKeyValue("event", "registration_of_a_known_address")
          .addKeyValue("userId", owner.get().id().value())
          .log("somebody registered with an address that has an account");
      return;
    }
    Token token = Token.create();
    Instant validUntil = clock.instant().plus(LINK_WORKS);
    UUID id =
        registrations.add(
            email, passwordHash, token.hash(), validUntil, TermsAndPrivacy.VERSION, marketingEmails);
    notification.send(
        "identity.confirm_address/" + id,
        email,
        new ConfirmAddressEmail("/verify-email#" + token.secret().reveal(), validUntil));
    LOG.atInfo()
        .addKeyValue("event", "registration_started")
        .addKeyValue("registrationId", id)
        .log("registration started");
  }

  public UserId confirm(Token link, Secret password) {
    limiter.countConnection(PASSWORDS_PER_CONNECTION);
    limiter.count(PASSWORDS_PER_LINK, HexFormat.of().formatHex(link.hash()));
    var registration =
        registrations
            .find(link.hash())
            .orElseThrow(() -> linkIsOver("no registration with this link is waiting"));
    if (!passwords.matches(password, registration.passwordHash())) {
      throw new ServiceException(
          IdentityErrorCode.WRONG_PASSWORD, "not the password of registration " + registration.id());
    }
    UserId user =
        transaction.execute(
            status -> {
              // First of all, because a second link of the same address waits here for the first one.
              UserId added =
                  users
                      .add(registration.email(), registration.passwordHash())
                      .orElseThrow(() -> linkIsOver("the address got an account in the meantime"));
              consents.recordNewAccount(
                  added,
                  registration.policyVersion(),
                  registration.askedAt(),
                  registration.marketingEmails());
              registrations.deleteAllOf(registration.email());
              events.publishEvent(new UserRegistered(added));
              return added;
            });
    LOG.atInfo()
        .addKeyValue("event", "account_created")
        .addKeyValue("registrationId", registration.id())
        .addKeyValue("userId", user.value())
        .log("account created");
    return user;
  }

  private static ServiceException linkIsOver(String reason) {
    return new ServiceException(IdentityErrorCode.LINK_EXPIRED, reason);
  }
}
