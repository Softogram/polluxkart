package com.polluxkart.notification.internal.transport;

/** Hands one email to a mail service. It makes one try, and whoever calls it decides about the next. */
public interface EmailSender {

  /** Returns the name that the mail service gave to the email. */
  String send(OutgoingEmail email);
}
