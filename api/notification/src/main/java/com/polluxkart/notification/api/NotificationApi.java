package com.polluxkart.notification.api;

import com.polluxkart.shared.EmailAddress;

/**
 * Emails to shoppers. Each email has its own method, so that a caller cannot forget a value or write a
 * text of its own.
 *
 * <p>A method returns as soon as the email is written down, and a job sends it within seconds. From then
 * on neither a restart nor a mail service that is down loses it. In rare cases it arrives twice.
 *
 * <p>Every method starts with a key, such as {@code identity.confirm_address/0198f0a2}: who sends it, what
 * it is, and the id of what it is about. A second call with the same key changes nothing. The key is
 * logged and kept, so it never holds an address, a name or a link.
 */
public interface NotificationApi {

  void send(String key, EmailAddress to, ConfirmAddressEmail email);

  void send(String key, EmailAddress to, AlreadyRegisteredEmail email);

  void send(String key, EmailAddress to, ResetPasswordEmail email);

  void send(String key, EmailAddress to, PasswordChangedEmail email);

  void send(String key, EmailAddress to, AuthenticatorSetUpEmail email);

  void send(String key, EmailAddress to, DataExportedEmail email);

  void send(String key, EmailAddress to, AccountDeletedEmail email);

  void send(String key, EmailAddress to, OrderPlacedEmail email);

  void send(String key, EmailAddress to, PaymentConfirmedEmail email);

  void send(String key, EmailAddress to, PaymentRanOutEmail email);

  void send(String key, EmailAddress to, RefundProcessedEmail email);

  void send(String key, EmailAddress to, OrderCancelledEmail email);

  void send(String key, EmailAddress to, LatePaymentEmail email);

  void send(String key, EmailAddress to, OrderShippedEmail email);

  void send(String key, EmailAddress to, OrderDeliveredEmail email);

  void send(String key, EmailAddress to, OrderSentBackEmail email);

  void send(String key, EmailAddress to, OrderReturnRequestedEmail email);

  void send(String key, EmailAddress to, OrderReturnDeclinedEmail email);

  void send(String key, EmailAddress to, OrderReturnedEmail email);

  void send(String key, EmailAddress to, CashPaidBackEmail email);

  void send(String key, EmailAddress to, ReplacementDueEmail email);

  void send(String key, EmailAddress to, ReplacementShippedEmail email);

  void send(String key, EmailAddress to, ReplacedEmail email);

  void send(String key, EmailAddress to, TrackingNumberCorrectedEmail email);
}
