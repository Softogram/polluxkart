package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import java.util.Objects;

/**
 * The shop paid back the cash of a returned order paid in cash, and an admin recorded it (#402). Published in the
 * record's transaction, so that its email follows. It names the order alone, never where the money went, because
 * events are kept for 30 days.
 */
public record CashPaidBack(OrderId order) {

  public CashPaidBack {
    Objects.requireNonNull(order, "order");
  }
}
