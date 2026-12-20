package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param slug the last part of its web address, which never changes
 * @param version counts the changes, so that nobody undoes what they have not seen
 */
public record Category(UUID id, String slug, long version, Content content) {

  /**
   * What an admin can change.
   *
   * @param parent the category that this one stands in, if any
   * @param hsnCode what a new product begins with, as {@code gstRateBps}
   * @param gstRateBps in hundredths of a percent, so 1800 is 18%
   */
  public record Content(
      String name, @Nullable UUID parent, @Nullable String hsnCode, @Nullable Integer gstRateBps) {}
}
