package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.notification.api.LatePaymentEmail;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * What becomes of a payment that came late (#144), for every status, payment status, coupon and mover of the cancel.
 * The ids are those of docs/design/test/issue-144-late-payment-capture.md.
 */
class LateRuleTest {

  private static final Money TOTAL = new Money(2_999_900L);

  private static LateOrder order(
      OrderStatus status, PaymentStatus payment, boolean coupon, Mover.@Nullable Kind cancelledBy) {
    return new LateOrder(
        status,
        PaymentMethod.ONLINE,
        payment,
        TOTAL,
        new ReservationId(UUID.randomUUID()),
        coupon,
        cancelledBy);
  }

  private static final LateOrder WAITING = order(OrderStatus.PENDING_PAYMENT, PaymentStatus.AWAITING, false, null);

  private static final LateOrder TIME_RAN_OUT =
      order(OrderStatus.CANCELLED, PaymentStatus.FAILED, false, Mover.Kind.SYSTEM);

  /** U1: an order that waits for its payment takes it on new stock, or gives it back without. */
  @Test
  void aWaitingOrderTakesThePaymentOnNewStock() {
    assertThat(LateRule.triesStock(WAITING)).isTrue();
    assertThat(LateRule.decide(WAITING, LateRule.Stock.HELD)).isEqualTo(LateDecision.HELD_AGAIN);
    assertThat(LateRule.decide(WAITING, LateRule.Stock.NONE)).isEqualTo(LateDecision.OUT_OF_STOCK);
    // Also with a coupon: its cancel never gave the coupon back, because there was none.
    LateOrder withCoupon = order(OrderStatus.PENDING_PAYMENT, PaymentStatus.AWAITING, true, null);
    assertThat(LateRule.decide(withCoupon, LateRule.Stock.HELD)).isEqualTo(LateDecision.HELD_AGAIN);
  }

  /** U2: an order that the shop cancelled when its time ran out comes back on new stock, or gives it back without. */
  @Test
  void anOrderCancelledWhenItsTimeRanOutComesBack() {
    assertThat(LateRule.triesStock(TIME_RAN_OUT)).isTrue();
    assertThat(LateRule.decide(TIME_RAN_OUT, LateRule.Stock.HELD)).isEqualTo(LateDecision.CAME_BACK);
    assertThat(LateRule.decide(TIME_RAN_OUT, LateRule.Stock.NONE)).isEqualTo(LateDecision.OUT_OF_STOCK);
  }

  /** U3: the same with a coupon gives the payment back, whatever the stock. */
  @Test
  void anOrderWhoseCouponWentBackNeverComesBack() {
    LateOrder withCoupon = order(OrderStatus.CANCELLED, PaymentStatus.FAILED, true, Mover.Kind.SYSTEM);
    assertThat(LateRule.triesStock(withCoupon)).isFalse();
    for (LateRule.Stock stock : LateRule.Stock.values()) {
      assertThat(LateRule.decide(withCoupon, stock)).isEqualTo(LateDecision.COUPON_GIVEN_BACK);
    }
  }

  /** U4: an order that its shopper or an admin cancelled, or the shop after a payment, gives every payment back. */
  @Test
  void anyOtherCancelGivesThePaymentBack() {
    List<LateOrder> others = new ArrayList<>();
    for (Mover.Kind by : List.of(Mover.Kind.SHOPPER, Mover.Kind.ADMIN)) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        others.add(order(OrderStatus.CANCELLED, payment, false, by));
        others.add(order(OrderStatus.CANCELLED, payment, true, by));
      }
    }
    for (PaymentStatus payment : EnumSet.of(PaymentStatus.CAPTURED, PaymentStatus.REFUND_PENDING, PaymentStatus.REFUNDED)) {
      others.add(order(OrderStatus.CANCELLED, payment, false, Mover.Kind.SYSTEM));
    }
    for (LateOrder other : others) {
      assertThat(LateRule.triesStock(other)).as(other.toString()).isFalse();
      for (LateRule.Stock stock : LateRule.Stock.values()) {
        assertThat(LateRule.decide(other, stock)).as(other + " " + stock).isEqualTo(LateDecision.CANCELLED_FIRST);
      }
    }
  }

  /** U5: an order that is paid, in any later status, keeps its own payment and gives this one back. */
  @Test
  void aPaidOrderGivesTheSecondPaymentBack() {
    Set<OrderStatus> paid = EnumSet.complementOf(EnumSet.of(OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED));
    assertThat(paid).contains(OrderStatus.CONFIRMED, OrderStatus.RETURNED);
    for (OrderStatus status : paid) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        LateOrder order = order(status, payment, false, null);
        assertThat(LateRule.triesStock(order)).isFalse();
        for (LateRule.Stock stock : LateRule.Stock.values()) {
          assertThat(LateRule.decide(order, stock)).as(status + " " + stock).isEqualTo(LateDecision.PAID_ALREADY);
        }
      }
    }
  }

  /** U4 of #167: an order that would come back to life for a deleted account gives the payment back instead. */
  @Test
  void anOrderOfADeletedAccountDoesNotComeBack() {
    assertThat(LateRule.needsItsShopper(TIME_RAN_OUT)).isTrue();
    assertThat(LateRule.decide(TIME_RAN_OUT, LateRule.Stock.NOBODY_WAITS)).isEqualTo(LateDecision.ACCOUNT_DELETED);
    // An account with an order that waits cannot be deleted, so nobody has to be asked about one.
    assertThat(LateRule.needsItsShopper(WAITING)).isFalse();
    assertThat(LateRule.needsItsShopper(order(OrderStatus.CANCELLED, PaymentStatus.FAILED, true, Mover.Kind.SYSTEM)))
        .as("a coupon went back, so it never comes back anyway")
        .isFalse();
    assertThat(LateRule.needsItsShopper(order(OrderStatus.CONFIRMED, PaymentStatus.CAPTURED, false, null))).isFalse();
  }

  /** U6: "out of stock" is said only after a real try. */
  @Test
  void anOrderThatTriesStockIsNeverDecidedWithoutATry() {
    for (LateOrder order : List.of(WAITING, TIME_RAN_OUT)) {
      assertThatThrownBy(() -> LateRule.decide(order, LateRule.Stock.NOT_TRIED))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("not tried");
    }
  }

  /** U7: exactly two kinds of order try for stock, and never one paid in cash. */
  @Test
  void exactlyTheOrdersThatTheShopGaveUpOnTryForStock() {
    int tries = 0;
    for (OrderStatus status : OrderStatus.values()) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        for (boolean coupon : List.of(false, true)) {
          for (Mover.Kind by : Mover.Kind.values()) {
            LateOrder order = order(status, payment, coupon, by);
            if (LateRule.triesStock(order)) {
              tries++;
              boolean waits = status == OrderStatus.PENDING_PAYMENT && payment == PaymentStatus.AWAITING;
              boolean ranOut =
                  status == OrderStatus.CANCELLED
                      && payment == PaymentStatus.FAILED
                      && !coupon
                      && by == Mover.Kind.SYSTEM;
              assertThat(waits || ranOut).as(order.toString()).isTrue();
            }
            LateOrder inCash =
                new LateOrder(
                    status,
                    PaymentMethod.CASH_ON_DELIVERY,
                    payment,
                    TOTAL,
                    new ReservationId(UUID.randomUUID()),
                    coupon,
                    by);
            assertThat(LateRule.triesStock(inCash)).isFalse();
          }
        }
      }
    }
    // A waiting order with any mover and either coupon, and one cancelled order.
    assertThat(tries).isEqualTo(2 * Mover.Kind.values().length + 1);
  }

  /** U8: two decisions keep the payment; the others give it back, each with its reason and its sentence. */
  @Test
  void eachDecisionKeepsOrGivesBack() {
    assertThat(EnumSet.allOf(LateDecision.class).stream().filter(LateDecision::keeps))
        .containsExactlyInAnyOrder(LateDecision.HELD_AGAIN, LateDecision.CAME_BACK);
    assertThat(LateDecision.PAID_ALREADY.refundReason()).isEqualTo(RefundReason.PAID_TWICE);
    for (LateDecision late :
        List.of(
            LateDecision.OUT_OF_STOCK,
            LateDecision.COUPON_GIVEN_BACK,
            LateDecision.CANCELLED_FIRST,
            LateDecision.ACCOUNT_DELETED)) {
      assertThat(late.refundReason()).isEqualTo(RefundReason.PAID_LATE);
    }
    Set<LatePaymentEmail.Why> said = new HashSet<>();
    for (LateDecision decision : LateDecision.values()) {
      if (decision.keeps()) {
        assertThatThrownBy(decision::refundReason).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(decision::why).isInstanceOf(IllegalStateException.class);
      } else if (decision == LateDecision.ACCOUNT_DELETED) {
        // Nobody is left to be told (#167).
        assertThatThrownBy(decision::why).isInstanceOf(IllegalStateException.class);
      } else {
        assertThat(decision.why().name()).isEqualTo(decision.name());
        said.add(decision.why());
      }
    }
    assertThat(said).containsExactlyInAnyOrder(LatePaymentEmail.Why.values());
  }

  /** U9: the keys of one attempt are the same each time, differ from each other and from another attempt's. */
  @Test
  void theKeysOfAnAttemptAreItsOwn() {
    UUID attempt = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    Set<UUID> keys =
        Set.of(
            LatePayments.stockKeyOf(attempt),
            LatePayments.moveKeyOf(attempt),
            LatePayments.refundKeyOf(attempt),
            LatePayments.stockKeyOf(other),
            LatePayments.moveKeyOf(other),
            LatePayments.refundKeyOf(other),
            attempt,
            other);
    assertThat(keys).hasSize(8);
    assertThat(LatePayments.stockKeyOf(attempt)).isEqualTo(LatePayments.stockKeyOf(attempt));
    assertThat(LatePayments.moveKeyOf(attempt)).isEqualTo(LatePayments.moveKeyOf(attempt));
    assertThat(LatePayments.refundKeyOf(attempt)).isEqualTo(LatePayments.refundKeyOf(attempt));
    // Never the key of the shopper's cancel of the same payment (#137).
    assertThat(LatePayments.refundKeyOf(attempt)).isNotEqualTo(CancelledOrders.keyOf(UUID.randomUUID(), attempt));
  }
}
