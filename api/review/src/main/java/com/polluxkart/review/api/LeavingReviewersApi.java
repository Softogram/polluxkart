package com.polluxkart.review.api;

import com.polluxkart.shared.UserId;

/** What review does when an account is deleted (#167). Review may not hear identity (Rule 7), so app asks. */
public interface LeavingReviewersApi {

  /**
   * Deletes the account's reviews, and what review knows of what it received, so no review of the account can come
   * later. A second call finds nothing, and changes nothing.
   */
  void forget(UserId account);
}
