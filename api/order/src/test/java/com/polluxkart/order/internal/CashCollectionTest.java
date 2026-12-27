package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The one rule of when an admin may record the cash of an order (#150), for the admin's page and the request alike.
 * The ids are those of docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
class CashCollectionTest {

  /** U1: exactly an order in cash, its cash to come, that reached its shopper. */
  @Test
  void theCashIsRecordedOnlyOfACashOrderAtItsShopper() {
    List<String> allowed = new ArrayList<>();
    for (PaymentMethod method : PaymentMethod.values()) {
      for (PaymentStatus payment : PaymentStatus.values()) {
        for (OrderStatus status : OrderStatus.values()) {
          if (CashCollection.mayRecord(method, payment, status)) {
            allowed.add(method + " " + payment + " " + status);
          }
        }
      }
    }

    assertThat(allowed)
        .containsExactlyInAnyOrder(
            "CASH_ON_DELIVERY COD_PENDING DELIVERED",
            "CASH_ON_DELIVERY COD_PENDING RETURN_REQUESTED",
            "CASH_ON_DELIVERY COD_PENDING RETURNED");
  }
}
