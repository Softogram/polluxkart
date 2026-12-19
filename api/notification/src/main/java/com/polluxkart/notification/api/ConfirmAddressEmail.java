package com.polluxkart.notification.api;

import java.time.Instant;

/**
 * Asks a new shopper to show that an address is theirs.
 *
 * <p>It has no field for a name on purpose. Anybody can type a stranger's address into the form, and what
 * they type as a name would reach that stranger as a message from us.
 *
 * @param page the page of our website that the link opens. It ends with a secret that is as good as a
 *     password.
 * @param validUntil when the link stops working
 */
public record ConfirmAddressEmail(String page, Instant validUntil) {

  @Override
  public String toString() {
    return "ConfirmAddressEmail[validUntil=" + validUntil + "]";
  }
}
