package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import jakarta.mail.MessagingException;
import java.util.Properties;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Sends by SMTP, the language that mail servers speak with each other. On our own machines it reaches
 * Mailpit, a fake inbox, and nothing leaves the machine.
 */
final class SmtpEmailSender implements EmailSender {

  private static final String LONGEST_WAIT_MS = "5000";

  private final JavaMailSenderImpl server = new JavaMailSenderImpl();
  private final String from;

  SmtpEmailSender(String host, int port, EmailAddress from) {
    this.from = Sender.of(from);
    server.setHost(host);
    server.setPort(port);
    server.setDefaultEncoding("UTF-8");
    var limits = new Properties();
    limits.setProperty("mail.smtp.connectiontimeout", LONGEST_WAIT_MS);
    limits.setProperty("mail.smtp.timeout", LONGEST_WAIT_MS);
    limits.setProperty("mail.smtp.writetimeout", LONGEST_WAIT_MS);
    server.setJavaMailProperties(limits);
  }

  @Override
  public String send(OutgoingEmail email) {
    try {
      var message = server.createMimeMessage();
      var parts = new MimeMessageHelper(message, true);
      parts.setFrom(from);
      parts.setTo(email.to().value());
      parts.setSubject(email.subject());
      parts.setText(email.text(), email.html());
      server.send(message);
      return message.getMessageID();
    } catch (MailException | MessagingException e) {
      throw new EmailNotSent(e.getClass().getSimpleName(), true);
    }
  }
}
