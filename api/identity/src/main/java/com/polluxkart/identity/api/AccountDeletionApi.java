package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;

/**
 * The end of a shopper's account (#167). The program asks the shopper's orders between the two steps, because
 * identity may not (Rule 7).
 */
public interface AccountDeletionApi {

  /**
   * How the shopper has to show that it is they. Changes nothing.
   *
   * @throws com.polluxkart.shared.ServiceException {@code account_is_admin} for an admin's account
   */
  DeletionProof proofFor(UserId user, SessionToken session);

  /**
   * Makes sure that it is they. Changes nothing.
   *
   * @throws com.polluxkart.shared.ServiceException {@code account_is_admin}, {@code wrong_current_password}, {@code
   *     sign_in_again}, or {@code rate_limited} after too many wrong passwords
   */
  void confirm(ConfirmDeletion asked);

  /**
   * Deletes the account for good, and publishes {@link AccountDeleted}. A second time changes nothing. Call it only
   * after {@link #confirm}.
   *
   * @throws com.polluxkart.shared.ServiceException {@code account_is_admin} when they became one meanwhile
   */
  void delete(UserId user);
}
