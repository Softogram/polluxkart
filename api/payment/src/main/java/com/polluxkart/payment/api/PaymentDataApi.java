package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

/** What payment keeps about a shopper, for the copy of their own data (#166). */
public interface PaymentDataApi {

  /**
   * Every attempt to pay these orders, those of one shopper, the oldest first. payment knows no shopper: the caller
   * names their orders.
   */
  List<SavedPayment> paymentsOf(List<OrderId> orders);
}
