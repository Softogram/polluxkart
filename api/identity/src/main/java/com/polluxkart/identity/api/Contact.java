package com.polluxkart.identity.api;

import com.polluxkart.shared.EmailAddress;
import org.jspecify.annotations.Nullable;

/**
 * How to reach a shopper.
 *
 * @param name what they want to be called, or null when they have not said it
 */
public record Contact(EmailAddress email, @Nullable String name) {

  @Override
  public String toString() {
    return "[contact]";
  }
}
