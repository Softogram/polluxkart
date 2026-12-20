package com.polluxkart.notification.internal.transport;

import com.polluxkart.shared.EmailAddress;
import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.BadRequestException;
import software.amazon.awssdk.services.sesv2.model.Content;

/** Sends through SES, Amazon's mail service. */
final class SesEmailSender implements EmailSender {

  private static final Duration LONGEST_WAIT = Duration.ofSeconds(5);

  private final SesV2Client ses;
  private final String from;

  /** Uses the rights of the server it runs on, and nothing else. So no key exists that could be stolen. */
  SesEmailSender(String region, EmailAddress from) {
    this(region, from, InstanceProfileCredentialsProvider.create(), null, LONGEST_WAIT);
  }

  /** For tests, which have a stand-in at another address. */
  SesEmailSender(
      String region,
      EmailAddress from,
      AwsCredentialsProvider rights,
      URI address,
      Duration longestWait) {
    this.from = Sender.of(from);
    this.ses =
        SesV2Client.builder()
            .region(Region.of(region))
            .credentialsProvider(rights)
            .endpointOverride(address)
            .httpClientBuilder(
                UrlConnectionHttpClient.builder()
                    .connectionTimeout(longestWait)
                    .socketTimeout(longestWait))
            .overrideConfiguration(
                settings ->
                    settings
                        .apiCallTimeout(longestWait)
                        // The outbox tries again, minutes later. A second try at once could send it twice.
                        .retryStrategy(AwsRetryStrategy.doNotRetry()))
            .build();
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
