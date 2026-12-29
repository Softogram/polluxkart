package com.polluxkart.catalog.internal;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param slug the last part of its web address, which never changes
 * @param version counts the changes, so that nobody undoes what they have not seen
 */
public record Category(UUID id, String slug, long version, Content content, Look look) {

  /**
   * What an admin can change.
   *
   * @param parent the category that this one stands in, if any
   * @param hsnCode what a new product begins with, as {@code gstRateBps}
   * @param gstRateBps in hundredths of a percent, so 1800 is 18%
   */
  public record Content(
      String name, @Nullable UUID parent, @Nullable String hsnCode, @Nullable Integer gstRateBps) {}

  /**
   * How it looks in the tiles of the front page and in the menu. Only a category at the top has one. The picture
   * wins when both are there, and a parcel stands in for neither.
   *
   * @param picture the id of a picture of the media service
   */
  public record Look(@Nullable CategoryIcon icon, @Nullable UUID picture) {

    public static final Look NONE = new Look(null, null);

    public boolean isEmpty() {
      return equals(NONE);
    }
  }

  /**
   * One that shoppers see, because something is on sale in it or inside it.
   *
   * @param products on sale in it and in those inside it, each once
   */
  public record Shown(Category category, long products) {}
}
