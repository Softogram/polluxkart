package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * The rules of a payback of cash (#402), before anything is read or written: which orders may have one, what the
 * admin's details become, which are refused, and when a second press is the same press. The ids are those of
 * docs/design/test/issue-402-cash-paid-back.md.
 */
class CashPaybackRulesTest {

  private static final Money TOTAL = new Money(2_999_900);

  private static final String UPI_ID = "shopper.402@okaxis";

  /** U1: every way to pay with every payment status and every status, generated from the enums. */
  @Test
  void onlyAReturnedOrderInCashWhoseCashIsOwed() {
    List<String> allowed = new ArrayList<>();
    for (PaymentMethod method : PaymentMethod.values()) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        for (OrderStatus status : OrderStatus.values()) {
          if (CashPayback.mayRecord(method, payment, status)) {
            allowed.add(method + " " + payment + " " + status);
          }
        }
      }
    }

    assertThat(allowed).containsExactly("CASH_ON_DELIVERY REFUND_PENDING RETURNED");
  }

  /** U2: the spaces at the ends go, the IFSC and the reference become capitals, and the UPI ID stays as typed. */
  @Test
  void theDetailsAreKeptTrimmedAndTheCodesInCapitals() {
    var upi = new PaybackAsked(TOTAL, PaybackWay.UPI, "  Shopper.402@okaxis\t", null, null, " 412345678901 ");
    var bank =
        new PaybackAsked(
            TOTAL, PaybackWay.BANK_TRANSFER, null, " 123456789012 ", " sbin0001234 ", "sbin526363123456");

    assertThat(upi.upiId()).isEqualTo("Shopper.402@okaxis");
    assertThat(upi.reference()).isEqualTo("412345678901");
    assertThat(bank.accountNumber()).isEqualTo("123456789012");
    assertThat(bank.ifsc()).isEqualTo("SBIN0001234");
    assertThat(bank.reference()).isEqualTo("SBIN526363123456");
  }

  /**
   * U3: an amount of nothing, a field that its way needs and lacks, one of the other way, and one out of its form are
   * refused, and no refusal names what was typed.
   */
  @Test
  void detailsThatDoNotFitTheirWayAreRefused() {
    List<Supplier<PaybackAsked>> refused =
        List.of(
            () -> new PaybackAsked(Money.ZERO, PaybackWay.UPI, UPI_ID, null, null, "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, null, null, null, "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, "123456789012", null, "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, "SBIN0001234", "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, "shopper.402", null, null, "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "41234"),
            () -> new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "4123-4567-8901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.BANK_TRANSFER, UPI_ID, "123456789012", "SBIN0001234", "SBIN1"),
            () -> new PaybackAsked(TOTAL, PaybackWay.BANK_TRANSFER, null, "12345678", "SBIN0001234", "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.BANK_TRANSFER, null, "123456789012", null, "412345678901"),
            () -> new PaybackAsked(TOTAL, PaybackWay.BANK_TRANSFER, null, "123456789012", "SBIN1001234", "412345678901"));

    for (Supplier<PaybackAsked> each : refused) {
      assertThatThrownBy(each::get)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageNotContainingAny(UPI_ID, "123456789012", "SBIN0001234", "412345678901");
    }
  }

  /**
   * U4: a second press is the same press when it asks the same, after the trimming; and once where the money went was
   * forgotten, when it asks the same amount, way and reference.
   */
  @Test
  void aSecondPressIsTheSamePressOnlyWhenItAsksTheSame() {
    var asked = new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "412345678901");
    var kept = new CashPayback(new OrderId(UUID.randomUUID()), UUID.randomUUID(), CashPayback.Sent.of(asked), admin(), now(), null);
    var forgotten =
        new CashPayback(
            kept.order(),
            kept.key(),
            new CashPayback.Sent(TOTAL, PaybackWay.UPI, null, null, null, "412345678901"),
            kept.by(),
            kept.at(),
            now());

    assertThat(kept.is(new PaybackAsked(TOTAL, PaybackWay.UPI, " " + UPI_ID, null, null, "412345678901 "))).isTrue();
    assertThat(kept.is(new PaybackAsked(new Money(2_999_901), PaybackWay.UPI, UPI_ID, null, null, "412345678901")))
        .isFalse();
    assertThat(kept.is(new PaybackAsked(TOTAL, PaybackWay.UPI, "someone@okaxis", null, null, "412345678901")))
        .isFalse();
    assertThat(kept.is(new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "412345678902"))).isFalse();
    assertThat(
            kept.is(
                new PaybackAsked(TOTAL, PaybackWay.BANK_TRANSFER, null, "123456789012", "SBIN0001234", "412345678901")))
        .isFalse();
    assertThat(forgotten.is(asked)).isTrue();
    assertThat(forgotten.is(new PaybackAsked(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "412345678902"))).isFalse();
  }

  /** U5: a record that was forgotten keeps nothing of where the money went, and one that was not keeps it. */
  @Test
  void aRecordIsKeptOrForgottenWhole() {
    var where = new CashPayback.Sent(TOTAL, PaybackWay.UPI, UPI_ID, null, null, "412345678901");
    var nowhere = new CashPayback.Sent(TOTAL, PaybackWay.UPI, null, null, null, "412345678901");

    assertThatThrownBy(() -> new CashPayback(new OrderId(UUID.randomUUID()), UUID.randomUUID(), where, admin(), now(), now()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CashPayback(new OrderId(UUID.randomUUID()), UUID.randomUUID(), nowhere, admin(), now(), null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static UserId admin() {
    return new UserId(UUID.randomUUID());
  }

  private static Instant now() {
    return Instant.parse("2026-12-29T10:00:00Z");
  }
}
