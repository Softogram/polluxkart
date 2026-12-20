package com.polluxkart.notification.internal.transport;

import java.util.List;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Reads the reports from a queue at Amazon, where its mail service puts them. Only our own server may open
 * the queue. So, unlike at an address that Amazon calls, nobody can hand us a forged report.
 */
final class SqsDeliveryReports implements DeliveryReports {

  /** The most that Amazon hands out at once. */
  private static final int AT_ONCE = 10;

  private final SqsClient sqs;
  private final String queue;

  /** The queue as {@code <number of the account>/<name>}. */
  SqsDeliveryReports(Amazon amazon, String queue) {
    this.sqs = amazon.reach(SqsClient.builder());
    this.queue = "https://sqs." + amazon.region() + ".amazonaws.com/" + queue;
  }

  @Override
  public List<Report> next() {
    // Without the second of waiting, Amazon asks only some of its machines, and may miss a report.
    return sqs
        .receiveMessage(
            request -> request.queueUrl(queue).maxNumberOfMessages(AT_ONCE).waitTimeSeconds(1))
        .messages()
        .stream()
        .map(message -> new Report(message.body(), message.receiptHandle()))
        .toList();
  }

  @Override
  public void done(Report report) {
    sqs.deleteMessage(request -> request.queueUrl(queue).receiptHandle(report.receipt()));
  }
}
