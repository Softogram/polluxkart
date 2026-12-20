package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.EmailNotSent;
import com.polluxkart.notification.internal.transport.EmailSender;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.shared.EncryptionKey;
import com.polluxkart.shared.Job;
import java.security.GeneralSecurityException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends the emails that wait. An email that fails is tried again for a day and then given up.
 *
 * <p>An email is sent first and marked as sent afterwards. A server that dies between the two sends it
 * again later, because an email that arrives twice is better than one that never does.
 */
@Component
class SendEmails implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(SendEmails.class);

  /** With the pauses of {@link Outbox#claim} these take 24 hours. */
  static final int TRIES = 30;

  /** At five seconds each, the longest that a try takes, they still fit into one run. */
  private static final int IN_ONE_RUN = 50;

  private final Outbox outbox;
  private final Suppressions suppressions;
  private final EncryptionKey contentKey;
  private final EmailSender sender;
  private final JsonMapper json = new JsonMapper();

  SendEmails(
      Outbox outbox,
      Suppressions suppressions,
      NotificationSettings settings,
      EmailSender sender) {
    this.outbox = outbox;
    this.suppressions = suppressions;
    this.contentKey = settings.contentKey();
    this.sender = sender;
  }

  @Override
  public String name() {
    return "email_sending";
  }

  /** Somebody who creates an account waits for this email in front of the screen. */
  @Override
  public Duration every() {
    return Duration.ofSeconds(5);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    int sent = 0;
    for (int i = 0; i < IN_ONE_RUN; i++) {
      var email = outbox.claim();
      if (email.isEmpty()) {
        break;
      }
      try {
        sent += send(email.get()) ? 1 : 0;
      } catch (EmailNotSent e) {
        boolean last = !e.canWorkLater() || email.get().attempt() >= TRIES;
        if (last) {
          outbox.giveUp(email.get().id());
        }
        about(last ? Level.ERROR : Level.WARN, last ? "email_given_up" : "email_failed", email.get())
            .addKeyValue("reason", e.getMessage())
            .log(last ? "email given up" : "email not sent, and tried again later");
        if (e.canWorkLater()) {
          // Whatever stopped this one will probably stop the next one too.
          break;
        }
      }
    }
    return sent;
  }

  /** Returns false when the address is on the list of those that get no email. */
  private boolean send(Outbox.Claimed email) {
    OutgoingEmail content = read(email);
    // Asked now and not when the email was written down, because the list may have grown since.
    if (suppressions.contains(content.to())) {
      outbox.suppress(email.id());
      about(Level.INFO, "email_suppressed", email).log("email not sent, the address is suppressed");
      return false;
    }
    String id = sender.send(content);
    outbox.markSent(email.id(), id);
    about(Level.INFO, "email_sent", email)
        .addKeyValue("providerMessageId", id)
        .log("email sent");
    return true;
  }

  private OutgoingEmail read(Outbox.Claimed email) {
    try {
      return json.readValue(
          contentKey.decrypt(email.content(), email.key()), OutgoingEmail.class);
    } catch (GeneralSecurityException e) {
      // It works again once the server has the key back that the email was written with.
      throw new EmailNotSent("written with another key", true);
    }
  }

  private static LoggingEventBuilder about(Level level, String event, Outbox.Claimed email) {
    return LOG.atLevel(level)
        .addKeyValue("event", event)
        .addKeyValue("emailId", email.id())
        .addKeyValue("emailKey", email.key())
        .addKeyValue("attempt", email.attempt());
  }
}
