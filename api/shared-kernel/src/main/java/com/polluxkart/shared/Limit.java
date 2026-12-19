package com.polluxkart.shared;

import java.time.Duration;

/**
 * How often something may happen, such as 10 sign-ins in 15 minutes.
 *
 * @param name what is limited, for our logs, such as {@code sign_in_per_email}
 */
public record Limit(String name, int times, Duration per) {

  public Limit {
    if (name.isBlank() || times < 1 || !per.isPositive()) {
      throw new IllegalArgumentException("a limit needs a name, a number and a period");
    }
  }
}
