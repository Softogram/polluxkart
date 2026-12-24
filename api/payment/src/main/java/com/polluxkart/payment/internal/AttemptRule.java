package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import java.util.Collection;

/**
 * Whether an order's next attempt may start, from its attempts as they are (#141). One rule for starting one under the
 * hold of the order's row, and for telling a page whether "Pay now" would start one.
 */
final class AttemptRule {

  private AttemptRule() {}

  /**
   * @param made how many attempts the order has
   * @param statuses where each of them stands
   */
  static NextAttempt next(int made, Collection<AttemptStatus> statuses) {
    if (statuses.stream().anyMatch(AttemptStatus::paid)) {
      return NextAttempt.BEING_CHECKED;
    }
    if (made >= PaymentApi.MOST_ATTEMPTS) {
      return NextAttempt.ATTEMPTS_USED_UP;
    }
    return NextAttempt.CAN_START;
  }
}
