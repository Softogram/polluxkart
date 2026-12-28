package com.polluxkart.catalog.api;

import java.time.Instant;
import java.util.Objects;

/**
 * Shoppers would see other seller details in the footer of every page now (#171). The program publishes it in the
 * transaction of invoice's news, because invoice may not depend on catalog (Rule 7), and catalog tells the website, as
 * it does for a new price. It belongs to catalog, as {@code AuditEntry} belongs to audit.
 *
 * @param changedAt when the details changed
 */
public record SellerOutdated(Instant changedAt) {

  public SellerOutdated {
    Objects.requireNonNull(changedAt, "changedAt");
  }
}
