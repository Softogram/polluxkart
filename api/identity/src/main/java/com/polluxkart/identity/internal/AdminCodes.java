package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.AuthenticatorSetUp;
import com.polluxkart.identity.internal.persistence.Authenticators;
import com.polluxkart.identity.internal.persistence.Authenticators.Authenticator;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.shared.EncryptionKey;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * What an admin shows besides the password: a code from an app on their phone. So somebody who knows the
 * password, or reads their emails, still cannot open the admin area.
 */
@Service
public class AdminCodes {

  /** A code has a million possibilities, and three of them are right at any moment. */
  static final Limit CODES_PER_USER = new Limit("codes_per_user", 5, Duration.ofMinutes(15));

  private static final Logger LOG = LoggerFactory.getLogger(AdminCodes.class);

  /**
   * What the app has to know. Whoever sees it can make the codes, so it is shown once.
   *
   * @param key for typing it in
   * @param address the same as a link that opens the app, and for the picture that a phone scans
   */
  public record NewApp(String key, String address) {

    @Override
    public String toString() {
      return "[new app]";
    }
  }

  private final Authenticators authenticators;
  private final Users users;
  private final Guesses guesses;
  private final EncryptionKey encryption;
  private final ApplicationEventPublisher events;
  private final AuditTrail audit;
  private final TransactionTemplate transaction;
  private final Clock clock;

  AdminCodes(
      Authenticators authenticators,
      Users users,
      Guesses guesses,
      IdentitySettings settings,
      ApplicationEventPublisher events,
      AuditTrail audit,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.authenticators = authenticators;
    this.users = users;
    this.guesses = guesses;
    this.encryption = settings.authenticatorKey();
    this.events = events;
    this.audit = audit;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  public boolean hasApp(UserId admin) {
    return authenticators.find(admin).filter(Authenticator::isSetUp).isPresent();
  }

  /**
   * Always with a new key. Otherwise somebody who knows the password could look at the key first, and wait
   * until the admin sets up the app with it.
   *
   * @param shop the name that the app shows, such as staging.example.com. Each of our servers has another one,
   *     because some apps put a new entry in the place of one with the same name
   */
  public NewApp begin(UserId admin, String shop) {
    byte[] key = AppCodes.newKey();
    if (!authenticators.begin(admin, encryption.encrypt(key, ownerOf(admin)), clock.instant())) {
      throw new ServiceException(
          IdentityErrorCode.AUTHENTICATOR_EXISTS, "user " + admin.value() + " has an app");
    }
    String readable = AppCodes.readable(key);
    return new NewApp(readable, addressOf(readable, shop, users.account(admin).email().value()));
  }

  /** The first right code also finishes setting up the app. The caller needs a new session afterwards. */
  public void enter(UserId admin, String code) {
    guesses.count(
        CODES_PER_USER, admin.value().toString(), AuditedAction.USER_CODES_BLOCKED, () -> admin);
    Authenticator app =
        authenticators.find(admin).orElseThrow(() -> wrong(admin, "there is no app"));
    long step =
        AppCodes.stepOf(code, keyOf(app, admin), clock.instant())
            .orElseThrow(() -> wrong(admin, "it is not one of now"));
    transaction.executeWithoutResult(
        status -> {
          if (!authenticators.use(admin, app.key(), step)) {
            throw wrong(admin, "it was used before");
          }
          if (!app.isSetUp()) {
            audit.ownerDid(AuditedAction.USER_AUTHENTICATOR_SET_UP, admin);
            events.publishEvent(new AuthenticatorSetUp(admin, clock.instant()));
          }
        });
    LOG.atInfo()
        .addKeyValue("event", "code_entered")
        .addKeyValue("userId", admin.value())
        .log("an admin entered a code");
  }

  private byte[] keyOf(Authenticator app, UserId admin) {
    try {
      return encryption.decrypt(app.key(), ownerOf(admin));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("the key of the app was encrypted with another key", e);
    }
  }

  /** So that somebody who can write to the database cannot give their own app to an admin. */
  private static String ownerOf(UserId admin) {
    return "identity.authenticators/" + admin.value();
  }

  /** As Google described it for its app. All the others read it too. */
  private static String addressOf(String key, String shop, String email) {
    return UriComponentsBuilder.fromUriString("otpauth://totp/{shop}:{email}")
        .queryParam("secret", "{key}")
        .queryParam("issuer", "{shop}")
        .encode()
        .build(Map.of("shop", shop, "email", email, "key", key))
        .toString();
  }

  private static ServiceException wrong(UserId admin, String why) {
    return new ServiceException(
        IdentityErrorCode.WRONG_CODE, "code of user " + admin.value() + " refused, " + why);
  }
}
