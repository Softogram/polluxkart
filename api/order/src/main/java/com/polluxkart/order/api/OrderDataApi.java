package com.polluxkart.order.api;

import com.polluxkart.shared.UserId;
import java.util.List;

/** What the order service gives for a shopper's copy of their own data (#166). */
public interface OrderDataApi {

  /** Every order of the account, the newest first, as it was placed. None for an account without orders. */
  List<SavedOrder> ordersOf(UserId account);

  /**
   * The cash that the shop paid back of each returned order of the account paid in cash (#402), the newest first,
   * with where it went. None for an account without one.
   */
  List<SavedPayback> paybacksOf(UserId account);
}
