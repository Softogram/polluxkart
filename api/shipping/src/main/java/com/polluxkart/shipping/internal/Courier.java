package com.polluxkart.shipping.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A company that carries the shop's parcels. It is never deleted, only hidden.
 *
 * @param version counts the changes of the name and the tracking page, so that nobody undoes what they have
 *     not seen
 * @param trackingPage the text of its {@link TrackingPage}, or null when it has none
 */
public record Courier(
    UUID id, long version, String name, @Nullable String trackingPage, CourierStatus status) {

  /** It was checked before it was saved, and the database holds the same rules. */
  public @Nullable TrackingPage page() {
    return TrackingPage.of(trackingPage);
  }
}
