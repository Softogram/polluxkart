package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;

/** A finished email. The same text is there twice: for programs that show HTML, and for those that do not. */
public record OutgoingEmail(EmailAddress to, String subject, String text, String html) {

  @Override
  public String toString() {
    return "[email]";
  }
}
