package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import org.jspecify.annotations.Nullable;

/**
 * What a shopper shows to delete their account (#167).
 *
 * @param session of the browser that asks
 * @param password what they typed, or null when the account has none
 */
public record ConfirmDeletion(UserId user, SessionToken session, @Nullable String password) {

  @Override
  public String toString() {
    return "[deletion of " + user.value() + "]";
  }
}
