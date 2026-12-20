package com.polluxkart.notification.internal.transport;

import java.util.List;

/**
 * What the mail service says later about emails that it took, such as that the mailbox does not exist. They
 * wait there until we have read them.
 */
public interface DeliveryReports {

  /**
   * @param text as the mail service wrote it
   * @param receipt says which one it is when we are done with it
   */
  record Report(String text, String receipt) {

    /** The text is full of addresses. */
    @Override
    public String toString() {
      return "[report]";
    }
  }

  /** Some of those that wait, or none. Until {@link #done}, each of them comes again after some minutes. */
  List<Report> next();

  void done(Report report);
}
