package com.polluxkart.payment.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

/** What payment keeps about orders: for the copy of a shopper's own data (#166), and for an admin's page (#139). */
public interface PaymentDataApi {

  /**
   * Every attempt to pay these orders, the oldest first. payment knows no shopper: the caller names the orders, and
   * has checked who asks.
   */
  List<SavedPayment> paymentsOf(List<OrderId> orders);
}
