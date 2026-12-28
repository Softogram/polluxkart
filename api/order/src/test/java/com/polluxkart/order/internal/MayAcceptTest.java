package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Which orders the shop may accept a return of (#401), before anything is read or written: one paid online always, and
 * one paid in cash only once its cash is recorded, because the shop owes back only cash that it holds. The id is that
 * of docs/design/test/issue-401-accept-returns.md.
 */
class MayAcceptTest {

  /** U6: every way to pay with every payment status, generated from the enums, so that a new one fails here. */
  @Test
  void onlineAlwaysAndInCashOnlyOnceItsCashIsRecorded() {
    List<String> allowed = new ArrayList<>();
    for (PaymentMethod method : PaymentMethod.values()) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        if (AdminReturns.mayAccept(method, payment)) {
          allowed.add(method + " " + payment);
        }
      }
    }

    List<String> online = new ArrayList<>();
    for (PaymentStatus payment : PaymentStatus.values()) {
      online.add("ONLINE " + payment);
    }
    online.add("CASH_ON_DELIVERY COD_COLLECTED");
    assertThat(PaymentMethod.values()).containsExactly(PaymentMethod.ONLINE, PaymentMethod.CASH_ON_DELIVERY);
    assertThat(allowed).containsExactlyElementsOf(online);
  }
}
