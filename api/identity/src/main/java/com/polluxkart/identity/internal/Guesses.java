package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Stops whoever guesses a password or a code, and tells the audit log. */
@Component
class Guesses {

  /** Whoever goes on trying all day leaves a short list and not thousands of lines. */
  private static final Duration WRITTEN_DOWN_EVERY = Duration.ofHours(1);

  private final RateLimiter limiter;
  private final AuditTrail audit;
  private final TransactionTemplate transaction;

  Guesses(RateLimiter limiter, AuditTrail audit, PlatformTransactionManager transactions) {
    this.limiter = limiter;
    this.audit = audit;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Counts one try, and refuses it when there were too many.
   *
   * @param account whose account it is about, or nobody's. It is asked only when a try is refused
   */
  void count(
      Limit limit, String who, AuditedAction whenRefused, Supplier<@Nullable UserId> account) {
    try {
      limiter.count(limit, who);
    } catch (ServiceException tooMany) {
      if (limiter.allows(new Limit(limit.name() + "_written_down", 1, WRITTEN_DOWN_EVERY), who)) {
        UserId user = account.get();
        // Also without an account. Otherwise the time of the answer would tell.
        transaction.executeWithoutResult(status -> audit.strangerDid(whenRefused, user));
      }
      throw tooMany;
    }
  }
}
