package com.polluxkart.notification.internal;

import com.polluxkart.notification.api.SuppressionReason;
import com.polluxkart.notification.internal.transport.DeliveryReports;
import com.polluxkart.notification.internal.transport.DeliveryReports.Report;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.Job;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the mail service which emails bounced and which were called spam, and stops writing to these
 * addresses. Amazon stops all emails of a sender who goes on, and nobody could order or sign in then.
 */
@Component
class ReadDeliveryReports implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(ReadDeliveryReports.class);

  /** Ten reports each. Whatever is left then waits for the next run. */
  private static final int IN_ONE_RUN = 20;

  private final DeliveryReports reports;
  private final Suppressions suppressions;
  private final Outbox outbox;
  private final JsonMapper json = new JsonMapper();

  ReadDeliveryReports(DeliveryReports reports, Suppressions suppressions, Outbox outbox) {
    this.reports = reports;
    this.suppressions = suppressions;
    this.outbox = outbox;
  }

  @Override
  public String name() {
    return "email_reports";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(10);
  }

  @Override
  public int run() {
    int read = 0;
    for (int i = 0; i < IN_ONE_RUN; i++) {
      var next = reports.next();
      if (next.isEmpty()) {
        break;
      }
      for (Report report : next) {
        if (read(report)) {
          // Afterwards, so that a server that dies in between reads it again and loses nothing.
          reports.done(report);
          read++;
        }
      }
    }
    return read;
  }

  /** One that we cannot read stays. After some times Amazon puts it aside, where a person can look at it. */
  private boolean read(Report report) {
    try {
      follow(json.readTree(report.text()));
      return true;
    } catch (JacksonException | IllegalArgumentException e) {
      // Without the error itself, which may repeat an address.
      LOG.atError()
          .addKeyValue("event", "email_report_unreadable")
          .addKeyValue("reason", e.getClass().getSimpleName())
          .log("a report of the mail service cannot be read");
      return false;
    }
  }

  private void follow(JsonNode report) {
    switch (text(report, "notificationType")) {
      case "Bounce" -> {
        var bounce = report.required("bounce");
        // Any other one passes, such as a mailbox that is full. Amazon has tried for hours by then.
        boolean forGood = text(bounce, "bounceType").equals("Permanent");
        if (forGood) {
          suppress(bounce.required("bouncedRecipients"), SuppressionReason.BOUNCE);
        }
        log("email_bounced", forGood, report);
      }
      case "Complaint" -> {
        var complaint = report.required("complaint");
        // Some people take an email out of the spam folder, and that is reported too.
        boolean spam = !complaint.path("complaintFeedbackType").asString("").equals("not-spam");
        if (spam) {
          suppress(complaint.required("complainedRecipients"), SuppressionReason.COMPLAINT);
        }
        log("email_called_spam", spam, report);
      }
      // It arrived, or Amazon tried whether the queue works.
      case "Delivery", "AmazonSnsSubscriptionSucceeded" -> {}
      default -> throw new IllegalArgumentException("an unknown kind of report");
    }
  }

  private void suppress(JsonNode recipients, SuppressionReason reason) {
    for (JsonNode recipient : recipients) {
      suppressions.add(new EmailAddress(text(recipient, "emailAddress")), reason);
    }
  }

  private void log(String event, boolean suppressed, JsonNode report) {
    String id = text(report.required("mail"), "messageId");
    LOG.atInfo()
        .addKeyValue("event", event)
        .addKeyValue("suppressed", suppressed)
        .addKeyValue("providerMessageId", id)
        // It leads to the account or the order, without naming the address.
        .addKeyValue("emailKey", outbox.keyOf(id).orElse("unknown"))
        .log("the mail service reported a problem");
  }

  private static String text(JsonNode node, String field) {
    return node.required(field).asString();
  }
}
