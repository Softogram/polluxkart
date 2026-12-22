package com.polluxkart.order.api;

import com.polluxkart.shared.UserId;
import java.util.List;

/** What the order service gives for a shopper's copy of their own data (#166). */
public interface OrderDataApi {

  /** Every order of the account, the newest first, as it was placed. None for an account without orders. */
  List<SavedOrder> ordersOf(UserId account);
}
