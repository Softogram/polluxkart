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

  /**
   * Razorpay's messages about the attempts of these orders, the oldest first, for the copy of a shopper's own data
   * (#140). A message that names no attempt of the shop belongs to nobody's copy.
   */
  List<SavedPaymentMessage> messagesOf(List<OrderId> orders);

  /**
   * Every refund of these orders' attempts, the oldest first (#145): for the copy of a shopper's own data, and for an
   * admin's page of an order.
   */
  List<SavedRefund> refundsOf(List<OrderId> orders);
}
