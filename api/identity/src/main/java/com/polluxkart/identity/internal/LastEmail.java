package com.polluxkart.identity.internal;

import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.identity.internal.persistence.Farewells;
import com.polluxkart.notification.api.AccountDeletedEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.SuppressionsApi;
import com.polluxkart.shared.EmailAddress;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Tells the owner of a deleted account that it is gone (#167), in case it was not they, and then forgets the address:
 * here, and on the list of addresses that get no email. Address and text wait encrypted in the outbox, and are wiped
 * there once the email is sent.
 */
@Component
class LastEmail {

  private final Farewells farewells;
  private final NotificationApi notification;
  private final SuppressionsApi suppressions;

  LastEmail(Farewells farewells, NotificationApi notification, SuppressionsApi suppressions) {
    this.farewells = farewells;
    this.notification = notification;
    this.suppressions = suppressions;
  }

  /** The key names the account, so a run that stopped before it forgot the address writes no second email. */
  @ApplicationModuleListener(id = "identity.account_deleted_email", propagation = Propagation.NOT_SUPPORTED)
  void on(AccountDeleted event) {
    EmailAddress to = farewells.of(event.userId()).orElse(null);
    if (to == null) {
      // The event came a second time, and the first one did it all.
      return;
    }
    if (suppressions.of(to) == null) {
      notification.send(
          "identity.account_deleted/" + event.userId().value(), to, new AccountDeletedEmail(event.at()));
    } else {
      // Nothing arrives there, so there is no email, and no reason to remember the address.
      suppressions.lift(to);
    }
    farewells.forget(event.userId());
  }
}
