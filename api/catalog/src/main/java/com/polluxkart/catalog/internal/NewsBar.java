package com.polluxkart.catalog.internal;

import org.jspecify.annotations.Nullable;

/**
 * The thin bar above the header of every page for shoppers (#438), such as "No deliveries on 26 January."
 *
 * @param sentence plain text, or null when there is no bar
 * @param version to send back with a change
 */
public record NewsBar(@Nullable String sentence, long version) {

  /** So that the bar stays thin: one line on a laptop, and three on a phone. The database has the same limit. */
  public static final int LONGEST = 120;
}
