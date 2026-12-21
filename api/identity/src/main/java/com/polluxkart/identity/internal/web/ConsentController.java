package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.ConsentBook;
import com.polluxkart.identity.internal.ConsentBook.Standing;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What the signed-in shopper agreed to, and their choice about offers. Nobody reaches another's. */
@RestController
class ConsentController {

  private final ConsentBook consents;

  ConsentController(ConsentBook consents) {
    this.consents = consents;
  }

  @GetMapping("/api/v1/me/consents")
  ConsentsView readConsents(@AuthenticationPrincipal UserId user) {
    Standing standing = consents.standingOf(user);
    var terms = standing.terms();
    return new ConsentsView(
        terms == null ? null : new TermsAccepted(terms.version(), terms.at()),
        new MarketingEmailsChoice(standing.marketingEmails(), standing.since()));
  }

  /** One press says yes, and one press stops. A choice that is so already changes nothing. */
  @PutMapping("/api/v1/me/consents/marketing-emails")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void chooseMarketingEmails(
      @AuthenticationPrincipal UserId user, @Valid @RequestBody MarketingEmailsForm form) {
    consents.chooseMarketingEmails(user, form.given());
  }

  /**
   * @param terms null for an account from before the records began
   */
  record ConsentsView(@Nullable TermsAccepted terms, MarketingEmailsChoice marketingEmails) {}

  /** Which texts of the terms and the privacy policy they agreed to, and when. */
  record TermsAccepted(String version, Instant acceptedAt) {}

  /**
   * @param since when the yes began while it holds, when it ended after that, and null for somebody who never
   *     said yes
   */
  record MarketingEmailsChoice(boolean given, @Nullable Instant since) {}

  record MarketingEmailsForm(@NotNull Boolean given) {}
}
