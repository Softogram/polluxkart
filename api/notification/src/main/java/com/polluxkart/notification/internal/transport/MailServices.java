package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import java.net.URI;

/**
 * Chooses the mail service. Its address has the form {@code ses://ap-south-1/123456789012/bounces}, which
 * is a region of Amazon's and a queue there, or {@code smtp://localhost:1025}.
 */
public final class MailServices {

  private MailServices() {}

  public static EmailSender senderAt(URI service, EmailAddress from) {
    return switch (service.getScheme()) {
      case "ses" -> new SesEmailSender(Amazon.in(service.getHost()), from);
      case "smtp" -> new SmtpEmailSender(service.getHost(), service.getPort(), from);
      default -> throw unknown(service);
    };
  }

  public static DeliveryReports reportsOf(URI service) {
    return switch (service.getScheme()) {
      case "ses" ->
          new SqsDeliveryReports(Amazon.in(service.getHost()), service.getPath().substring(1));
      case "smtp" -> new NoDeliveryReports();
      default -> throw unknown(service);
    };
  }

  private static IllegalArgumentException unknown(URI service) {
    return new IllegalArgumentException("no mail service speaks " + service.getScheme());
  }
}
