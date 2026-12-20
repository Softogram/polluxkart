package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import java.net.URI;

/** Chooses the mail service. */
public final class EmailSenders {

  private EmailSenders() {}

  /** The address has the form {@code ses://ap-south-1} or {@code smtp://localhost:1025}. */
  public static EmailSender at(URI transport, EmailAddress from) {
    return switch (transport.getScheme()) {
      case "ses" -> new SesEmailSender(transport.getHost(), from);
      case "smtp" -> new SmtpEmailSender(transport.getHost(), transport.getPort(), from);
      default -> throw new IllegalArgumentException("no mail service speaks " + transport.getScheme());
    };
  }
}
