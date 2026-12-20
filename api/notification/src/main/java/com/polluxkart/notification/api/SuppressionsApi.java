package com.polluxkart.notification.api;

import com.polluxkart.shared.EmailAddress;

/**
 * The addresses that get no email from us. One joins the list when the mailbox does not exist, or when its
 * owner calls an email of ours spam.
 */
public interface SuppressionsApi {

  /**
   * Sends emails there again, from now on. What was not sent in the meantime stays unsent.
   *
   * @return false when the address was not on the list
   */
  boolean lift(EmailAddress address);
}
