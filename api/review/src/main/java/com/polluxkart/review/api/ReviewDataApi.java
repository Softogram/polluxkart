package com.polluxkart.review.api;

import com.polluxkart.shared.UserId;
import java.util.List;

/** Review's part of a shopper's copy of their own data (#166). */
public interface ReviewDataApi {

  /** Every review of the account, the newest first, with the names that catalog knows now. Changes nothing. */
  List<SavedReview> reviewsOf(UserId account);
}
