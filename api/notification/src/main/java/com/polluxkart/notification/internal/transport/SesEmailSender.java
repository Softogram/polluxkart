package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.BadRequestException;
import software.amazon.awssdk.services.sesv2.model.Content;

/** Sends through SES, Amazon's mail service. */
final class SesEmailSender implements EmailSender {

  private final SesV2Client ses;
  private final String from;

  /** It must not try twice, because the second try could send the email a second time. */
  SesEmailSender(Amazon amazon, EmailAddress from) {
    this.from = Sender.of(from);
    this.ses = amazon.reach(SesV2Client.builder());
  }

  @Override
  public String send(OutgoingEmail email) {
    try {
      return ses.sendEmail(
              request ->
                  request
                      .fromEmailAddress(from)
                      .destination(to -> to.toAddresses(email.to().value()))
                      .content(
                          content ->
                              content.simple(
                                  message ->
                                      message
                                          .subject(utf8(email.subject()))
                                          .body(
                                              body ->
                                                  body.text(utf8(email.text()))
                                                      .html(utf8(email.html()))))))
          .messageId();
    } catch (BadRequestException e) {
      throw new EmailNotSent(reason(e), false);
    } catch (SdkException e) {
      throw new EmailNotSent(reason(e), true);
    }
  }

  private static Content utf8(String text) {
    return Content.builder().data(text).charset("UTF-8").build();
  }

  /** The kind of error only. Its message can read: priya@example.com is not verified. */
  private static String reason(SdkException e) {
    return e instanceof AwsServiceException answer && answer.awsErrorDetails() != null
        ? answer.statusCode() + " " + answer.awsErrorDetails().errorCode()
        : e.getClass().getSimpleName();
  }
}
