package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

/** What a delivered order held, for those who may only speak of what somebody received (#160). */
public interface DeliveredLinesApi {

  /**
   * The lines of an order that was marked delivered at least once, also when it was returned since, in the order of
   * the order. Empty for an order that never reached its shopper, and for one that order does not know. Changes
   * nothing.
   */
  List<DeliveredLine> linesOf(OrderId order);
}
