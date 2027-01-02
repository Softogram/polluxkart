package com.polluxkart.notification.internal;

import com.polluxkart.notification.api.AccountDeletedEmail;
import com.polluxkart.notification.api.AlreadyRegisteredEmail;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.notification.api.CashPaidBackEmail;
import com.polluxkart.notification.api.ConfirmAddressEmail;
import com.polluxkart.notification.api.DataExportedEmail;
import com.polluxkart.notification.api.LatePaymentEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.notification.api.OrderDeliveredEmail;
import com.polluxkart.notification.api.OrderPlacedEmail;
import com.polluxkart.notification.api.OrderReturnDeclinedEmail;
import com.polluxkart.notification.api.OrderReturnRequestedEmail;
import com.polluxkart.notification.api.OrderReturnedEmail;
import com.polluxkart.notification.api.OrderSentBackEmail;
import com.polluxkart.notification.api.OrderShippedEmail;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.PaymentConfirmedEmail;
import com.polluxkart.notification.api.PaymentRanOutEmail;
import com.polluxkart.notification.api.RefundProcessedEmail;
import com.polluxkart.notification.api.ReplacedEmail;
import com.polluxkart.notification.api.ReplacementDueEmail;
import com.polluxkart.notification.api.ReplacementShippedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.notification.api.TrackingNumberCorrectedEmail;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.EncryptionKey;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an email down for {@link SendEmails}. The text is finished here and not when it is sent, so a
 * mistake in a template reaches the caller, and an email that waits survives a release with other templates.
 */
@Component
class Notifications implements NotificationApi {

  private static final Logger LOG = LoggerFactory.getLogger(Notifications.class);

  /** Without an at sign, so that nobody can put an address into it. */
  private static final Pattern KEY = Pattern.compile("[a-z]+\\.[a-z0-9_]+/[A-Za-z0-9-]+");

  private final EmailTemplates templates;
  private final Outbox outbox;
  private final EncryptionKey contentKey;
  private final JsonMapper json = new JsonMapper();

  Notifications(EmailTemplates templates, Outbox outbox, NotificationSettings settings) {
    this.templates = templates;
    this.outbox = outbox;
    this.contentKey = settings.contentKey();
  }

  @Override
  public void send(String key, EmailAddress to, ConfirmAddressEmail email) {
    write(key, to, "confirm-address", email);
  }

  @Override
  public void send(String key, EmailAddress to, AlreadyRegisteredEmail email) {
    write(key, to, "already-registered", email);
  }

  @Override
  public void send(String key, EmailAddress to, ResetPasswordEmail email) {
    write(key, to, "reset-password", email);
  }

  @Override
  public void send(String key, EmailAddress to, PasswordChangedEmail email) {
    write(key, to, "password-changed", email);
  }

  @Override
  public void send(String key, EmailAddress to, AuthenticatorSetUpEmail email) {
    write(key, to, "authenticator-set-up", email);
  }

  @Override
  public void send(String key, EmailAddress to, DataExportedEmail email) {
    write(key, to, "data-exported", email);
  }

  @Override
  public void send(String key, EmailAddress to, AccountDeletedEmail email) {
    write(key, to, "account-deleted", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderPlacedEmail email) {
    write(key, to, "order-placed", email);
  }

  @Override
  public void send(String key, EmailAddress to, PaymentConfirmedEmail email) {
    write(key, to, "payment-confirmed", email);
  }

  @Override
  public void send(String key, EmailAddress to, PaymentRanOutEmail email) {
    write(key, to, "payment-ran-out", email);
  }

  @Override
  public void send(String key, EmailAddress to, RefundProcessedEmail email) {
    write(key, to, "refund-processed", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderCancelledEmail email) {
    write(key, to, "order-cancelled", email);
  }

  @Override
  public void send(String key, EmailAddress to, LatePaymentEmail email) {
    write(key, to, "late-payment", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderShippedEmail email) {
    write(key, to, "order-shipped", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderDeliveredEmail email) {
    write(key, to, "order-delivered", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderSentBackEmail email) {
    write(key, to, "order-sent-back", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderReturnRequestedEmail email) {
    write(key, to, "order-return-requested", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderReturnDeclinedEmail email) {
    write(key, to, "order-return-declined", email);
  }

  @Override
  public void send(String key, EmailAddress to, OrderReturnedEmail email) {
    write(key, to, "order-returned", email);
  }

  @Override
  public void send(String key, EmailAddress to, CashPaidBackEmail email) {
    write(key, to, "cash-paid-back", email);
  }

  @Override
  public void send(String key, EmailAddress to, ReplacementDueEmail email) {
    write(key, to, "replacement-due", email);
  }

  @Override
  public void send(String key, EmailAddress to, ReplacementShippedEmail email) {
    write(key, to, "replacement-shipped", email);
  }

  @Override
  public void send(String key, EmailAddress to, ReplacedEmail email) {
    write(key, to, "replaced", email);
  }

  @Override
  public void send(String key, EmailAddress to, TrackingNumberCorrectedEmail email) {
    write(key, to, "tracking-number-corrected", email);
  }

  private void write(String key, EmailAddress to, String template, Record email) {
    if (!KEY.matcher(key).matches()) {
      throw new IllegalArgumentException(
          "the key of an email has the form service.what_it_is/id-of-what-it-is-about");
    }
    byte[] content = json.writeValueAsBytes(templates.fill(template, to, email));
    outbox
        .add(key, template, contentKey.encrypt(content, key))
        .ifPresentOrElse(
            id ->
                LOG.atInfo()
                    .addKeyValue("event", "email_queued")
                    .addKeyValue("emailId", id)
                    .addKeyValue("emailKey", key)
                    .log("email queued"),
            () ->
                LOG.atInfo()
                    .addKeyValue("event", "email_repeated")
                    .addKeyValue("emailKey", key)
                    .log("email was queued before"));
  }
}
