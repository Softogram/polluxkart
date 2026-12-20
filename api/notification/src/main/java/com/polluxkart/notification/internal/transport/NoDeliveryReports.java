package com.polluxkart.notification.internal.transport;

import java.util.List;

/** The fake inbox on our own machines takes every email, and never says anything afterwards. */
final class NoDeliveryReports implements DeliveryReports {

  @Override
  public List<Report> next() {
    return List.of();
  }

  @Override
  public void done(Report report) {
    throw new IllegalStateException("there are no reports");
  }
}
