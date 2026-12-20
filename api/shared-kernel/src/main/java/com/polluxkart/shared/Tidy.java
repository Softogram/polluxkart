package com.polluxkart.shared;

import org.jspecify.annotations.Nullable;

/**
 * What people type, without what they did not mean. It runs before the rules of a form are checked, so a
 * rule sees what will be stored.
 */
public final class Tidy {

  private Tidy() {}

  /** Without spaces at the ends, line breaks and invisible signs. What is empty then was not given. */
  public static @Nullable String text(@Nullable String typed) {
    if (typed == null) {
      return null;
    }
    String tidy = typed.replaceAll("[\\s\\p{Z}\\p{Cc}]+", " ").strip();
    return tidy.isEmpty() ? null : tidy;
  }

  /** People write 411 001 and 98765-43210. */
  public static @Nullable String digits(@Nullable String typed) {
    String text = text(typed);
    return text == null ? null : text.replaceAll("[ ()-]", "");
  }

  /** People also write +91 or 0 in front of it. */
  public static @Nullable String mobile(@Nullable String typed) {
    String digits = digits(typed);
    return digits == null ? null : digits.replaceFirst("^(\\+?91|0)(?=[0-9]{10}$)", "");
  }
}
