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
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The accounts that exist, and who may use them. */
@Service
public class Accounts {

  static final Limit SIGN_INS_PER_EMAIL =
      new Limit("sign_ins_per_email", 10, Duration.ofMinutes(15));

  /** Whoever goes on trying all day leaves a short list and not thousands of lines. */
  static final Limit BLOCKS_WRITTEN_DOWN =
      new Limit("sign_in_blocks_written_down", 1, Duration.ofHours(1));

  static final Limit SIGN_INS_PER_CONNECTION =
      new Limit("sign_ins_per_connection", 100, Duration.ofMinutes(15));

  /** What somebody sees about their own account. */
  public record Profile(EmailAddress email, Role role, boolean hasPassword) {}

  private final Users users;
  private final Passwords passwords;
  private final RateLimiter limiter;
  private final AuditTrail audit;
  private final TransactionTemplate transaction;

  /** The password of nobody. */
  private final String otherHash;

  Accounts(
      Users users,
      Passwords passwords,
      RateLimiter limiter,
      AuditTrail audit,
      PlatformTransactionManager transactions) {
    this.users = users;
    this.passwords = passwords;
    this.limiter = limiter;
    this.audit = audit;
    this.transaction = new TransactionTemplate(transactions);
    this.otherHash = passwords.hash(Token.create().secret());
  }

  /**
   * Finds the account that this address and this password belong to. Whatever is wrong, the caller learns
   * the same and has waited as long, because the slow part is done in any case: also for an unknown
   * address, and for somebody without a password, who always uses Google.
   */
  public UserId signIn(EmailAddress email, Secret password) {
    limiter.countConnection(SIGN_INS_PER_CONNECTION);
    String who = email.value().toLowerCase(Locale.ROOT);
    try {
      limiter.count(SIGN_INS_PER_EMAIL, who);
    } catch (ServiceException tooMany) {
      if (limiter.allows(BLOCKS_WRITTEN_DOWN, who)) {
        writeDownTheBlock(email);
      }
      throw tooMany;
    }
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
    return new Profile(account.email(), account.role(), account.passwordHash() != null);
  }

  /** Also for an address without an account. Otherwise the time of the answer would tell. */
  private void writeDownTheBlock(EmailAddress email) {
    UserId user = users.findAccount(email).map(Account::id).orElse(null);
    transaction.executeWithoutResult(
        status -> audit.strangerDid(AuditedAction.USER_SIGN_IN_BLOCKED, user));
  }

  private static ServiceException refused(String reason) {
    return new ServiceException(IdentityErrorCode.INVALID_CREDENTIALS, reason);
  }
}
