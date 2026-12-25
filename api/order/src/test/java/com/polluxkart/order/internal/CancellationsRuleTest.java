package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The rules of a person's cancel, the shopper's (#137) and an admin's (#153), with no database. The ids are those of
 * their test plans.
 */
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

    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.ONLINE, twice, null))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.ONLINE, new Money(3_000_900)));
    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.ONLINE, List.of(), null))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.NOT_YET, null));
    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.CASH_ON_DELIVERY, List.of(), null))
        .isEqualTo(new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.IN_CASH, null));
    // #153: an admin's cancel carries what the shopper is told of why, whatever was paid.
    assertThat(
            CancelledOrders.emailOf(
                NUMBER, PaymentMethod.CASH_ON_DELIVERY, List.of(), OrderCancelledEmail.Why.ADDRESS_NOT_REACHABLE))
        .isEqualTo(
            new OrderCancelledEmail(
                NUMBER, PAGE, OrderCancelledEmail.Paid.IN_CASH, null, OrderCancelledEmail.Why.ADDRESS_NOT_REACHABLE));
    assertThat(CancelledOrders.emailOf(NUMBER, PaymentMethod.ONLINE, twice, OrderCancelledEmail.Why.OTHER).why())
        .isEqualTo(OrderCancelledEmail.Why.OTHER);
    assertThatThrownBy(() -> new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.IN_CASH, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OrderCancelledEmail(NUMBER, PAGE, OrderCancelledEmail.Paid.ONLINE, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /**
   * U3 of #153: a cancel gives back every payment that Razorpay took but those that went back by themselves as paid
   * twice, in their order, and the page names their sum.
   */
  @Test
  void aCancelGivesBackWhatTheOrderKept() {
    PaymentCaptured kept = taken(2_999_900);
    PaymentCaptured twice = taken(2_999_900);
    PaymentCaptured more = taken(1_000);

    assertThat(CancelledOrders.toGiveBack(List.of(kept, twice, more), Set.of(twice.payment())))
        .containsExactly(kept, more);
    assertThat(CancelledOrders.toGiveBack(List.of(kept), Set.of())).containsExactly(kept);
    assertThat(CancelledOrders.toGiveBack(List.of(twice), Set.of(twice.payment()))).isEmpty();
    assertThat(CancelledOrders.toGiveBack(List.of(), Set.of(UUID.randomUUID()))).isEmpty();
    assertThat(CancelledOrders.sumOf(List.of(kept, more))).isEqualTo(new Money(3_000_900));
    assertThat(CancelledOrders.sumOf(List.of())).isEqualTo(Money.ZERO);
  }

  /**
   * U4 of #153: each reason has the words that the shopper is told, one each, and suspected fraud is told only as an
   * order that could not be confirmed.
   */
  @Test
  void eachReasonIsToldInTheShoppersWords() {
    assertThat(CancelReason.SUSPECTED_FRAUD.toldAs()).isEqualTo(OrderCancelledEmail.Why.COULD_NOT_CONFIRM);
    assertThat(CancelReason.SHOPPER_ASKED.toldAs()).isEqualTo(OrderCancelledEmail.Why.YOU_ASKED);
    assertThat(CancelReason.OUT_OF_STOCK.toldAs()).isEqualTo(OrderCancelledEmail.Why.OUT_OF_STOCK);
    assertThat(CancelReason.ADDRESS_NOT_REACHABLE.toldAs()).isEqualTo(OrderCancelledEmail.Why.ADDRESS_NOT_REACHABLE);
    assertThat(CancelReason.OTHER.toldAs()).isEqualTo(OrderCancelledEmail.Why.OTHER);
    assertThat(Arrays.stream(CancelReason.values()).map(CancelReason::toldAs).collect(Collectors.toSet()))
        .containsExactlyInAnyOrder(OrderCancelledEmail.Why.values());
  }

  private static PaymentCaptured taken(long paise) {
    return new PaymentCaptured(ORDER, UUID.randomUUID(), new Money(paise), Instant.parse("2026-12-24T10:00:00Z"));
  }
}
