package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.ConsentPurpose;
import com.polluxkart.identity.api.ConsentsApi;
import com.polluxkart.identity.internal.persistence.Consents;
import com.polluxkart.identity.internal.persistence.Consents.Consent;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What each shopper agreed to. Every account agreed to the terms and the privacy policy when it was made.
 * Offers and news by email only after the shopper asked for them, and stopping them is one press, as easy as
 * asking for them.
 */
@Service
public class ConsentBook implements ConsentsApi {

  /** Each change is kept for years, so a script that presses the button all day must not fill the database. */
  static final Limit CHOICES_PER_ACCOUNT =
      new Limit("marketing_choices_per_account", 20, Duration.ofHours(1));

  private static final Logger LOG = LoggerFactory.getLogger(ConsentBook.class);

  /**
   * Where a shopper stands now.
   *
   * @param terms null for an account from before the records began
   * @param since when the yes to offers began while it holds, when it ended after that, and null for
   *     somebody who never said yes
   */
  public record Standing(@Nullable Accepted terms, boolean marketingEmails, @Nullable Instant since) {}

  /** Which texts they agreed to, and when. */
  public record Accepted(String version, Instant at) {}

  private final Consents consents;
  private final AuditTrail audit;
  private final RateLimiter limiter;
  private final TransactionTemplate transaction;
  private final Clock clock;

  ConsentBook(
      Consents consents,
      AuditTrail audit,
      RateLimiter limiter,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.consents = consents;
    this.audit = audit;
    this.limiter = limiter;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  @Override
  public boolean holds(UserId user, ConsentPurpose purpose) {
    return consents.holds(user, purpose);
  }

  public Standing standingOf(UserId user) {
    List<Consent> history = consents.of(user);
    Consent terms = newest(history, ConsentPurpose.TERMS_AND_PRIVACY);
    Accepted accepted =
        terms == null || terms.withdrawnAt() != null
            ? null
            : new Accepted(terms.policyVersion(), terms.grantedAt());
    Consent marketing = newest(history, ConsentPurpose.MARKETING_EMAILS);
    if (marketing == null) {
      return new Standing(accepted, false, null);
    }
    boolean holds = marketing.withdrawnAt() == null;
    return new Standing(accepted, holds, holds ? marketing.grantedAt() : marketing.withdrawnAt());
  }

  /** A choice that is so already changes nothing, and leaves no trace. */
  public void chooseMarketingEmails(UserId user, boolean given) {
    limiter.count(CHOICES_PER_ACCOUNT, user.value().toString());
    boolean changed =
        transaction.execute(
            status -> {
              Instant now = clock.instant();
              boolean done =
                  given
                      ? consents.grant(
                          user, ConsentPurpose.MARKETING_EMAILS, TermsAndPrivacy.VERSION, now)
                      : consents.withdraw(user, ConsentPurpose.MARKETING_EMAILS, now);
              if (done) {
                audit.ownerDid(
                    given
                        ? AuditedAction.USER_MARKETING_EMAILS_ALLOWED
                        : AuditedAction.USER_MARKETING_EMAILS_STOPPED,
                    user);
              }
              return done;
            });
    if (changed) {
      LOG.atInfo()
          .addKeyValue("event", given ? "marketing_emails_allowed" : "marketing_emails_stopped")
          .addKeyValue("userId", user.value())
          .log("marketing choice changed");
    }
  }

  /**
   * What a new account agreed to, in the transaction that makes it.
   *
   * @param at when they agreed, which for the form is when they sent it
   */
  void recordNewAccount(UserId user, String policyVersion, Instant at, boolean marketingEmails) {
    consents.grant(user, ConsentPurpose.TERMS_AND_PRIVACY, policyVersion, at);
    if (marketingEmails) {
      consents.grant(user, ConsentPurpose.MARKETING_EMAILS, policyVersion, at);
    }
  }

  private static @Nullable Consent newest(List<Consent> history, ConsentPurpose purpose) {
    return history.reversed().stream()
        .filter(consent -> consent.purpose() == purpose)
        .findFirst()
        .orElse(null);
  }
}
