package com.polluxkart.notification.api;

import java.time.Instant;

/**
 * Asks a new shopper to show that an address is theirs.
 *
 * <p>It has no field for a name on purpose. Anybody can type a stranger's address into the form, and what
 * they type as a name would reach that stranger as a message from us.
 *
 * @param link opens the page that confirms the address. Whoever has it can do that, so it is as secret as a
 *     password.
 * @param validUntil when the link stops working
 */
public record ConfirmAddressEmail(String link, Instant validUntil) {

  @Override
  public String toString() {
    return "ConfirmAddressEmail[validUntil=" + validUntil + "]";
  }
}
