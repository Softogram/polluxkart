package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** The accounts that exist, and who may use them. */
@Service
public class Accounts {

  static final Limit SIGN_INS_PER_EMAIL =
      new Limit("sign_ins_per_email", 10, Duration.ofMinutes(15));

  static final Limit SIGN_INS_PER_CONNECTION =
      new Limit("sign_ins_per_connection", 100, Duration.ofMinutes(15));

  /** What somebody sees about their own account. */
  public record Profile(
      EmailAddress email, @Nullable String name, Role role, boolean hasPassword) {}

  private final Users users;
  private final Passwords passwords;
  private final RateLimiter limiter;
  private final Guesses guesses;

  /** The password of nobody. */
  private final String otherHash;

  Accounts(Users users, Passwords passwords, RateLimiter limiter, Guesses guesses) {
    this.users = users;
    this.passwords = passwords;
    this.limiter = limiter;
    this.guesses = guesses;
    this.otherHash = passwords.hash(Token.create().secret());
  }

  /**
   * For the pages of admins, which show who did what: the name of each account, or else its email address.
   * Only those that exist, each once.
   */
  public Map<UUID, String> namesOf(Collection<UUID> ids) {
    var names = new LinkedHashMap<UUID, String>();
    users.namesOf(new LinkedHashSet<>(ids)).forEach(named -> names.put(named.id(), named.name()));
    return names;
  }

  /**
   * Finds the account that this address and this password belong to. Whatever is wrong, the caller learns
   * the same and has waited as long, because the slow part is done in any case: also for an unknown
   * address, and for somebody without a password, who always uses Google.
   */
  public UserId signIn(EmailAddress email, Secret password) {
    limiter.countConnection(SIGN_INS_PER_CONNECTION);
    guesses.count(
        SIGN_INS_PER_EMAIL,
        email.value().toLowerCase(Locale.ROOT),
        AuditedAction.USER_SIGN_IN_BLOCKED,
        () -> users.findAccount(email).map(Account::id).orElse(null));
    Optional<Account> found = users.findAccount(email);
    boolean matches =
        passwords.matches(password, found.map(Account::passwordHash).orElse(otherHash));
    Account account = found.orElseThrow(() -> refused("no account has this address"));
    if (!matches) {
      throw refused("wrong password for user " + account.id().value());
    }
    if (!account.active()) {
      throw refused("the account is disabled, user " + account.id().value());
    }
    return account.id();
  }

  public Profile profile(UserId user) {
    Account account = users.account(user);
    return new Profile(
        account.email(), account.name(), account.role(), account.passwordHash() != null);
  }

  public void rename(UserId user, @Nullable String name) {
    users.rename(user, name);
  }

  private static ServiceException refused(String reason) {
    return new ServiceException(IdentityErrorCode.INVALID_CREDENTIALS, reason);
  }
}
