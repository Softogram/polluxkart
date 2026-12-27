package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.api.UserRegistered;
import com.polluxkart.identity.internal.google.Google;
import com.polluxkart.identity.internal.google.GoogleProfile;
import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finds the account of somebody who has signed in at Google. The first time, they get one, and it has no
 * password.
 */
@Service
public class GoogleSignIn {

  /** Each asks Google something. */
  static final Limit PER_CONNECTION =
      new Limit("google_sign_ins_per_connection", 100, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(GoogleSignIn.class);

  private final Google google;
  private final Users users;
  private final Registrations registrations;
  private final ConsentBook consents;
  private final RateLimiter limiter;
  private final AuditTrail audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  GoogleSignIn(
      Google google,
      Users users,
      Registrations registrations,
      ConsentBook consents,
      RateLimiter limiter,
      AuditTrail audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.google = google;
    this.users = users;
    this.registrations = registrations;
    this.consents = consents;
    this.limiter = limiter;
    this.clock = clock;
    this.audit = audit;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
  }

  public UserId finish(Google.Question question, String cameBackTo, String state, String code) {
    limiter.countConnection(PER_CONNECTION);
    GoogleProfile profile = google.profile(question, cameBackTo, state, code);
    return transaction.execute(status -> userOf(profile));
  }

  private UserId userOf(GoogleProfile profile) {
    // First of all, because a second sign-in at the same moment waits here for the first one.
    Optional<UserId> added = users.addFromGoogle(profile.email(), profile.subject());
    if (added.isPresent()) {
      // They read next to the button that continuing means agreeing. There is no box for offers on this way.
      consents.recordNewAccount(added.get(), TermsAndPrivacy.VERSION, clock.instant(), false);
      registrations.deleteAllOf(profile.email());
      events.publishEvent(new UserRegistered(added.get()));
      LOG.atInfo()
          .addKeyValue("event", "account_created")
          .addKeyValue("userId", added.get().value())
          .log("account created with Google");
      return added.get();
    }
    Account account = users.findByGoogle(profile.subject()).orElseGet(() -> link(profile));
    if (!account.active()) {
      throw refused("the account is disabled, user " + account.id().value());
    }
    if (account.role() != Role.CUSTOMER) {
      throw refused("an admin has to use the password, user " + account.id().value());
    }
    return account.id();
  }

  /**
   * The address has an account already, so whoever reads its emails may use that account. Google can say
   * who that is only where it handles the emails itself.
   */
  private Account link(GoogleProfile profile) {
    if (!profile.runsTheAddress()) {
      throw new ServiceException(
          IdentityErrorCode.GOOGLE_NOT_LINKED, "the address has an account, and is not Google's");
    }
    Account account =
        users
            .linkToGoogle(profile.email(), profile.subject())
            .orElseThrow(() -> refused("the account of the address was deleted at this moment"));
    audit.ownerDid(AuditedAction.USER_LINKED_TO_GOOGLE, account.id());
    LOG.atInfo()
        .addKeyValue("event", "google_linked")
        .addKeyValue("userId", account.id().value())
        .log("account linked to Google");
    return account;
  }

  private static ServiceException refused(String reason) {
    return new ServiceException(IdentityErrorCode.GOOGLE_FAILED, reason);
  }
}
