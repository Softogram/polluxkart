package com.polluxkart;

import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.review.api.LeavingReviewersApi;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Asks review to forget an account that identity deleted (#160, #167). Review may not hear identity (Rule 7), and the
 * program may hear everybody, so it passes the news on and adds no rule of its own. A second delivery of the event
 * finds nothing, and changes nothing.
 */
@Component
class ReviewsOfDeletedAccounts {

  private final LeavingReviewersApi reviews;

  ReviewsOfDeletedAccounts(LeavingReviewersApi reviews) {
    this.reviews = reviews;
  }

  /** Outside a transaction, as every call to a service: review opens its own. */
  @ApplicationModuleListener(id = "app.reviews_of_deleted_account", propagation = Propagation.NOT_SUPPORTED)
  void on(AccountDeleted event) {
    reviews.forget(event.userId());
  }
}
