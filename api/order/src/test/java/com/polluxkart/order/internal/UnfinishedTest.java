package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.order.api.UnfinishedOrder.Reason;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Which orders stand in the way of deleting an account (#167), for every status, payment status, and refund that runs
 * or not. The ids are those of docs/design/test/issue-167-account-deletion.md.
 */
class UnfinishedTest {

  /** U1: whoever waits for a parcel, a payment or a return cannot go, whatever the money does. */
  @Test
  void anOrderUnderWayAlwaysStandsInTheWay() {
    var expected = new EnumMap<OrderStatus, Reason>(OrderStatus.class);
    expected.put(OrderStatus.PENDING_PAYMENT, Reason.NOT_PAID);
    expected.put(OrderStatus.CONFIRMED, Reason.NOT_DELIVERED);
    expected.put(OrderStatus.PACKED, Reason.NOT_DELIVERED);
    expected.put(OrderStatus.SHIPPED, Reason.NOT_DELIVERED);
    expected.put(OrderStatus.RETURN_REQUESTED, Reason.COMING_BACK);
    // U4 of #403: its shopper waits for the replacement's parcel.
    expected.put(OrderStatus.REPLACEMENT_DUE, Reason.NOT_DELIVERED);
    // M2 of #435: and while the replacement is on its way.
    expected.put(OrderStatus.REPLACEMENT_SHIPPED, Reason.NOT_DELIVERED);

    for (Map.Entry<OrderStatus, Reason> each : expected.entrySet()) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        assertThat(Unfinished.reasonOf(each.getKey(), payment, false))
            .as(each.getKey() + " " + payment)
            .contains(each.getValue());
        assertThat(Unfinished.reasonOf(each.getKey(), payment, true)).contains(each.getValue());
      }
    }
  }

  /** U2: an order that ended stands in the way exactly while the shop owes its shopper money. */
  @Test
  void anOrderThatEndedStandsInTheWayOnlyWhileMoneyIsOwed() {
    for (OrderStatus ended : new OrderStatus[] {OrderStatus.CANCELLED, OrderStatus.RTO, OrderStatus.RETURNED}) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        boolean owed =
            switch (payment) {
              case CAPTURED, REFUND_PENDING -> true;
              // Cash that was paid at the door is owed once the goods came back.
              case COD_COLLECTED -> ended == OrderStatus.RETURNED;
              case AWAITING, FAILED, REFUNDED, COD_PENDING -> false;
            };
        assertThat(Unfinished.reasonOf(ended, payment, false))
            .as(ended + " " + payment)
            .isEqualTo(owed ? Optional.of(Reason.MONEY_COMING_BACK) : Optional.empty());
        assertThat(Unfinished.reasonOf(ended, payment, true))
            .as("a refund of it runs")
            .contains(Reason.MONEY_COMING_BACK);
      }
    }
  }

  /** U3: a delivered order lets its shopper go, also while it could be returned, unless a refund runs. */
  @Test
  void aDeliveredOrderLetsItsShopperGo() {
    // M2 of #435: so does a replaced one, whose replacement was delivered.
    assertThat(Unfinished.reasonOf(OrderStatus.REPLACED, PaymentStatus.CAPTURED, false)).isEmpty();
    assertThat(Unfinished.reasonOf(OrderStatus.REPLACED, PaymentStatus.COD_COLLECTED, false)).isEmpty();
    assertThat(Unfinished.reasonOf(OrderStatus.REPLACED, PaymentStatus.CAPTURED, true))
        .contains(Reason.MONEY_COMING_BACK);
    assertThat(Unfinished.reasonOf(OrderStatus.DELIVERED, PaymentStatus.CAPTURED, false)).isEmpty();
    assertThat(Unfinished.reasonOf(OrderStatus.DELIVERED, PaymentStatus.COD_COLLECTED, false)).isEmpty();
    // Paid twice, and the second payment is on its way back.
    assertThat(Unfinished.reasonOf(OrderStatus.DELIVERED, PaymentStatus.CAPTURED, true))
        .contains(Reason.MONEY_COMING_BACK);
  }
}
