package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.AuthenticatorSetUp;
import com.polluxkart.identity.api.DataExported;
import com.polluxkart.identity.api.PasswordChanged;
import com.polluxkart.identity.api.PasswordResetAsked;
import com.polluxkart.identity.internal.persistence.ResetLinks;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.identity.internal.persistence.Users.Account;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.notification.api.DataExportedEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Writes the emails about passwords, codes and copies of a shopper's data, after whoever caused them has their
 * answer.
 */
@Component
class SecurityEmails {

  static final Duration LINK_WORKS = Duration.ofMinutes(30);

  private static final Logger LOG = LoggerFactory.getLogger(SecurityEmails.class);

  private final Users users;
  private final ResetLinks links;
  private final NotificationApi notification;
  private final Clock clock;

  SecurityEmails(Users users, ResetLinks links, NotificationApi notification, Clock clock) {
    this.users = users;
    this.links = links;
    this.notification = notification;
    this.clock = clock;
  }

  /**
   * A second run for the same event makes a second link and a second email. It cannot repeat the first
   * link, because we keep only its hash. Both work until one of them is used.
   */
  @ApplicationModuleListener(
      id = "identity.reset_password_email",
      propagation = Propagation.NOT_SUPPORTED)
  void on(PasswordResetAsked event) {
    UserId user = event.userId();
    if (user == null) {
      LOG.atInfo()
          .addKeyValue("event", "password_reset_of_an_unknown_address")
          .log("somebody asked for a new password with an address that has no account");
      return;
    }
    EmailAddress to = emailOf(user);
    if (to == null) {
      return;
    }
    Token token = Token.create();
    Instant validUntil = clock.instant().plus(LINK_WORKS);
    UUID id = links.add(user, token.hash(), validUntil);
    notification.send(
        "identity.reset_password/" + id,
        to,
        new ResetPasswordEmail("/reset-password#" + token.secret().reveal(), validUntil));
    LOG.atInfo()
        .addKeyValue("event", "password_reset_asked")
        .addKeyValue("userId", user.value())
        .log("link to a new password sent");
  }

  @ApplicationModuleListener(
      id = "identity.password_changed_email",
      propagation = Propagation.NOT_SUPPORTED)
  void on(PasswordChanged event) {
    EmailAddress to = emailOf(event.userId());
    if (to == null) {
      return;
    }
    notification.send(
        "identity.password_changed/%s-%d"
            .formatted(event.userId().value(), event.changedAt().toEpochMilli()),
        to,
        new PasswordChangedEmail(event.changedAt()));
  }

  @ApplicationModuleListener(
      id = "identity.authenticator_set_up_email",
      propagation = Propagation.NOT_SUPPORTED)
  void on(AuthenticatorSetUp event) {
    EmailAddress to = emailOf(event.userId());
    if (to == null) {
      return;
    }
    notification.send(
        "identity.authenticator_set_up/%s-%d"
            .formatted(event.userId().value(), event.setUpAt().toEpochMilli()),
        to,
        new AuthenticatorSetUpEmail(event.setUpAt()));
  }

  /** The key names the request, so a second delivery of the event writes no second email. */
  @ApplicationModuleListener(
      id = "identity.data_exported_email",
      propagation = Propagation.NOT_SUPPORTED)
  void on(DataExported event) {
    EmailAddress to = emailOf(event.userId());
    if (to == null) {
      return;
    }
    notification.send(
        "identity.data_exported/" + event.request(),
        to,
        new DataExportedEmail(event.at()));
  }

  /** Null when the account was deleted since (#167): its own last email said so, and nothing follows it. */
  private @Nullable EmailAddress emailOf(UserId user) {
    return users.findAccount(user).map(Account::email).orElse(null);
  }
}
