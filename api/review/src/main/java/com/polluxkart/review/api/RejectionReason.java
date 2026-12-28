package com.polluxkart.review.api;

/**
 * Why an admin did not publish a review (#161): one of four, all about its words. Few stars, a complaint, or a bad word
 * about the shop, the delivery or the price are never a reason, so none is here. The database knows the same four.
 */
public enum RejectionReason {
  /** Abusive, hateful or obscene words. */
  ABUSIVE,
  /** Personal details, such as a phone number, an email or an address. */
  PERSONAL_DETAILS,
  /** It is about something else than this product. */
  NOT_ABOUT_THE_PRODUCT,
  /** It advertises something, or has a link. */
  ADVERTISING
}
