package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.IdentityApi;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.identity.api.SignedInUser;
import com.polluxkart.identity.internal.persistence.UserSessions;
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

/** Who is signed in, and for how long. */
@Service
public class Sessions implements IdentityApi {

  /** Somebody who comes once a month never has to sign in again, until the second limit. */
  static final Duration UNUSED_AT_MOST = Duration.ofDays(30);

  public static final Duration AT_MOST = Duration.ofDays(180);

  /** A page asks several times at once, and not each of them needs to be written down. */
  static final Duration NOTED_EVERY = Duration.ofMinutes(1);

  private static final Logger LOG = LoggerFactory.getLogger(Sessions.class);

  private final UserSessions kept;
  private final Clock clock;

  Sessions(UserSessions kept, Clock clock) {
    this.kept = kept;
    this.clock = clock;
  }

  /** The browser is one that its owner recognises, such as "Chrome on Android". */
  public SessionToken start(UserId user, @Nullable String browser) {
    Token token = Token.create();
    kept.add(user, token.hash(), browser, clock.instant());
    LOG.atInfo()
        .addKeyValue("event", "signed_in")
        .addKeyValue("userId", user.value())
        .log("signed in");
    return new SessionToken(token.secret().reveal());
  }

  @Override
  public @Nullable SignedInUser whoIs(SessionToken session) {
    Instant now = clock.instant();
    var found =
        kept.find(hash(session), now.minus(UNUSED_AT_MOST), now.minus(AT_MOST)).orElse(null);
    if (found == null) {
      return null;
    }
    if (!found.lastUsedAt().plus(NOTED_EVERY).isAfter(now)) {
      kept.markUsed(found.id(), now);
    }
    return found.user();
  }

  public void end(SessionToken session) {
    if (kept.delete(hash(session))) {
      LOG.atInfo().addKeyValue("event", "signed_out").log("signed out");
    }
  }

  public List<Device> devicesOf(UserId user, SessionToken current) {
    Instant now = clock.instant();
    return kept.ofUser(user, hash(current), now.minus(UNUSED_AT_MOST), now.minus(AT_MOST));
  }

  public void endDevice(UserId user, UUID id) {
    if (!kept.delete(user, id)) {
      throw new ServiceException(IdentityErrorCode.SESSION_NOT_FOUND, "session " + id);
    }
    LOG.atInfo().addKeyValue("event", "device_signed_out").log("one device signed out");
  }

  public void endOtherDevices(UserId user, SessionToken current) {
    int ended = kept.deleteOthers(user, hash(current));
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
    return kept.deleteOver(now.minus(UNUSED_AT_MOST), now.minus(AT_MOST));
  }

  private static byte[] hash(SessionToken session) {
    return new Token(new Secret(session.value())).hash();
  }
}
