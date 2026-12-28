package com.polluxkart.review.api;

/** Where a review stands. Only a published one is shown or counted. */
public enum ReviewStatus {
  /** Written or changed by its writer, and an admin has yet to read it. */
  PENDING,
  PUBLISHED,
  /**
   * An admin did not publish it, or took it down, with a {@link RejectionReason} (#161). Its writer may change it, and
   * then it waits again.
   */
  REJECTED
}
