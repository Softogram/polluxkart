package com.polluxkart.notification.api;

import java.time.Instant;

/**
 * Leads somebody who forgot their password to a new one.
 *
 * @param page the page of our website that the link opens. It ends with a secret that is as good as a
 *     password.
 * @param validUntil when the link stops working
 */
public record ResetPasswordEmail(String page, Instant validUntil) {

  @Override
  public String toString() {
    return "ResetPasswordEmail[validUntil=" + validUntil + "]";
  }
}
