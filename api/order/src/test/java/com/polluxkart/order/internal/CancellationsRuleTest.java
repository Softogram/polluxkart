package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The rules of a shopper's cancel (#137), with no database. The ids are those of its test plan. */
class CancellationsRuleTest {

  private static final OrderId ORDER = new OrderId(UUID.randomUUID());
  private static final String NUMBER = "PK2612-00042";
  private static final String PAGE = "/account/orders/PK2612-00042";

  /** U1: the button shows until the order is packed, and not while a payment of it is being checked. */
  @Test
  void anOrderMayBeCancelledUntilItIsPacked() {
    Set<OrderStatus> may = EnumSet.of(OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED);
    for (OrderStatus status : OrderStatus.values()) {
      for (PayNow payNow : PayNow.values()) {
        assertThat(Cancellations.mayCancel(status, payNow))
            .as("%s while Pay now is %s", status, payNow)
            .isEqualTo(may.contains(status) && payNow != PayNow.BEING_CHECKED);
      }
    }
  }

  /** U3: one key for one move and one payment, and another for anything else. */
  @Test
  void aRefundsKeyNamesTheMoveAndThePayment() {
    UUID move = UUID.randomUUID();
    UUID payment = UUID.randomUUID();
    UUID key = CancelledOrders.keyOf(move, payment);

    assertThat(CancelledOrders.keyOf(move, payment)).isEqualTo(key);
    Set<UUID> others = new HashSet<>();
    others.add(key);
    others.add(CancelledOrders.keyOf(UUID.randomUUID(), payment));
    others.add(CancelledOrders.keyOf(move, UUID.randomUUID()));
    others.add(CancelledOrders.keyOf(payment, move));
    others.add(payment);
    others.add(move);
    assertThat(others).hasSize(6);
  }

  /** U4: the email says what goes back: everything that Razorpay took, nothing for cash, nothing when not paid. */
  @Test
  void theEmailSaysWhatGoesBack() {
    List<PaymentCaptured> twice = List.of(taken(2_999_900), taken(1_000));

    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.ONLINE, twice))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.ONLINE, new Money(3_000_900)));
    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.ONLINE, List.of()))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.NOT_YET, null));
    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.CASH_ON_DELIVERY, List.of()))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.IN_CASH, null));
    assertThatThrownBy(() -> new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.IN_CASH, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.ONLINE, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static PaymentCaptured taken(long paise) {
    return new PaymentCaptured(ORDER, UUID.randomUUID(), new Money(paise), Instant.parse("2026-12-24T10:00:00Z"));
  }
}
