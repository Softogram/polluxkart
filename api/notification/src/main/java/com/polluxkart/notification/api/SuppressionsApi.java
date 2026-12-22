package com.polluxkart.notification.api;

import com.polluxkart.shared.EmailAddress;
import org.jspecify.annotations.Nullable;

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

  /**
   * Whether the address is on the list, for its owner's copy of their data. Capital letters make no
   * difference.
   *
   * @return null when emails go there
   */
  @Nullable Suppression of(EmailAddress address);
}
