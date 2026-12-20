package com.polluxkart.catalog.internal;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One fact about each product of a category, such as the size of the display.
 *
 * @param key its name in the address of a filtered list, which never changes
 * @param version counts the changes, so that nobody undoes what they have not seen
 */
public record SpecField(UUID id, String key, Kind kind, long version, Content content) {

  public enum Kind {
    TEXT,
    NUMBER,
    YES_NO,
    /** One of a few answers, such as a colour. */
    CHOICE
  }

  /**
   * What an admin can change. The kind is not here, because the values of the products would not fit
   * any more.
   *
   * @param group the heading that it stands under, such as "Display"
   * @param unit only for a number, such as "GB"
   * @param choices only for a choice, in the order that shoppers see
   * @param variant each choice is sold as a version of its own, with its own price
   */
  public record Content(
      String label,
      String group,
      @Nullable String unit,
      List<String> choices,
      boolean filterable,
      boolean comparable,
      boolean variant) {}
}
