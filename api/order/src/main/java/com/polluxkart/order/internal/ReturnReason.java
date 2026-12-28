package com.polluxkart.order.internal;

import com.polluxkart.notification.api.OrderReturnRequestedEmail;

/**
 * Why a shopper asked to return a delivered order (#151): the owner's three reasons on #169, and never a change of
 * mind. The database knows the same three ({@code return_requests_reason_known}).
 */
public enum ReturnReason {
  /** It arrived damaged, such as a cracked screen or a crushed box. */
  DAMAGED,
  /** It does not work as it should. */
  FAULTY,
  /** It is not what the shopper ordered, such as another colour or model. */
  WRONG_ITEM;

  /** What the shopper's email says of it. */
  OrderReturnRequestedEmail.Why toldAs() {
    return switch (this) {
      case DAMAGED -> OrderReturnRequestedEmail.Why.DAMAGED;
      case FAULTY -> OrderReturnRequestedEmail.Why.FAULTY;
      case WRONG_ITEM -> OrderReturnRequestedEmail.Why.WRONG_ITEM;
    };
  }
}
