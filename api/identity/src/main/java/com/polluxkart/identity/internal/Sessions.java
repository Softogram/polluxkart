package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.AccountData.SignedInDevice;
import com.polluxkart.identity.api.IdentityApi;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.identity.api.SignedInUser;
import com.polluxkart.identity.internal.persistence.UserSessions;
import com.polluxkart.identity.internal.persistence.UserSessions.UserSession;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Who is signed in, and for how long. */
@Service
public class Sessions implements IdentityApi {

  /** No session lasts longer, so no cookie has to. */
  public static final Duration AT_MOST = Duration.ofDays(180);

  /** Somebody who comes once a month never has to sign in again, until the second limit. */
  private static final Lasts SHOPPER = new Lasts(Duration.ofDays(30), AT_MOST);

  /** A working day at most, and not much longer than a coffee at an open computer. */
  private static final Lasts ADMIN = new Lasts(Duration.ofMinutes(30), Duration.ofHours(12));

  /** How long a session goes on when nobody uses it, and in any case. */
  private record Lasts(Duration unused, Duration atMost) {

    static Lasts of(Role role) {
      return role == Role.ADMIN ? ADMIN : SHOPPER;
    }

    boolean isOver(UserSession session, Instant now) {
      return !session.lastUsedAt().plus(unused).isAfter(now)
          || !session.createdAt().plus(atMost).isAfter(now);
    }
  }

  /** A page asks several times at once, and not each of them needs to be written down. */
  static final Duration NOTED_EVERY = Duration.ofMinutes(1);

  private static final Logger LOG = LoggerFactory.getLogger(Sessions.class);

  private final UserSessions kept;
  private final Users users;
  private final AuditTrail audit;
  private final TransactionTemplate transaction;
  private final Clock clock;

  Sessions(
      UserSessions kept,
      Users users,
      AuditTrail audit,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.kept = kept;
    this.users = users;
    this.audit = audit;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * @param browser one that its owner recognises, such as "Chrome on Android"
   * @param codeEntered for an admin, whether they have entered the code after the password
   */
  public SessionToken start(UserId user, @Nullable String browser, boolean codeEntered) {
    Token token = Token.create();
    kept.add(user, token.hash(), browser, codeEntered, clock.instant());
    LOG.atInfo()
        .addKeyValue("event", "signed_in")
        .addKeyValue("userId", user.value())
        .log("signed in");
    return new SessionToken(token.secret().reveal());
  }

  @Override
  public @Nullable SignedInUser whoIs(SessionToken session) {
    Instant now = clock.instant();
    UserSession found = kept.find(hash(session)).orElse(null);
    if (found == null || Lasts.of(found.user().role()).isOver(found, now)) {
      return null;
    }
    if (!found.lastUsedAt().plus(NOTED_EVERY).isAfter(now)) {
      kept.markUsed(found.id(), now);
    }
    return found.user();
  }

  /** Whether somebody signed in with this browser no longer ago than that. Every sign-in begins a new session. */
  boolean beganWithin(SessionToken session, Duration ago) {
    Instant earliest = clock.instant().minus(ago);
    return kept.find(hash(session)).filter(found -> found.createdAt().isAfter(earliest)).isPresent();
  }

  public void end(SessionToken session) {
    if (kept.delete(hash(session))) {
      LOG.atInfo().addKeyValue("event", "signed_out").log("signed out");
    }
  }

  public List<Device> devicesOf(UserId user, SessionToken current) {
    Instant now = clock.instant();
    Lasts lasts = Lasts.of(users.account(user).role());
    return kept.ofUser(user, hash(current), now.minus(lasts.unused()), now.minus(lasts.atMost()));
  }

  /** The same browsers as {@link #devicesOf}, for the shopper's copy of their data. */
  List<SignedInDevice> signedInOf(UserId user, Role role) {
    Instant now = clock.instant();
    Lasts lasts = Lasts.of(role);
    return kept.signedInOf(user, now.minus(lasts.unused()), now.minus(lasts.atMost()));
  }

  public void endDevice(UserId user, UUID id) {
    transaction.executeWithoutResult(
        status -> {
          if (!kept.delete(user, id)) {
            throw new ServiceException(IdentityErrorCode.SESSION_NOT_FOUND, "session " + id);
          }
          audit.ownerDid(AuditedAction.USER_DEVICES_SIGNED_OUT, user);
        });
    LOG.atInfo().addKeyValue("event", "device_signed_out").log("one device signed out");
  }

  public void endOtherDevices(UserId user, SessionToken current) {
    int ended =
        transaction.execute(
            status -> {
              int others = kept.deleteOthers(user, hash(current));
              if (others > 0) {
                audit.ownerDid(AuditedAction.USER_DEVICES_SIGNED_OUT, user);
              }
              return others;
            });
    LOG.atInfo()
        .addKeyValue("event", "other_devices_signed_out")
        .addKeyValue("ended", ended)
        .log("all other devices signed out");
  }

  void endAll(UserId user) {
    kept.deleteAllOf(user);
  }

  int deleteOver() {
    Instant now = clock.instant();
    int deleted = 0;
    for (Role role : Role.values()) {
      Lasts lasts = Lasts.of(role);
      deleted += kept.deleteOver(role, now.minus(lasts.unused()), now.minus(lasts.atMost()));
    }
    return deleted;
  }

  private static byte[] hash(SessionToken session) {
    return new Token(new Secret(session.value())).hash();
  }
}
