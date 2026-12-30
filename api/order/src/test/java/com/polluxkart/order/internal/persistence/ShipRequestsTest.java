package com.polluxkart.order.internal.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.ServiceException;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/**
 * Which refusal of the database a ship request hears as a used e-way bill number (#431). The ids are those of
 * docs/design/test/issue-431-e-way-bills.md.
 */
class ShipRequestsTest {

  /** U4: only the key of the table of numbers is a used number; a key used twice stays the fault that it is. */
  @Test
  void onlyTheRuleOfOneNumberIsAUsedNumber() {
    assertThat(ShipRequests.usedNumber(refusedBy("eway_bill_numbers_pkey")))
        .isInstanceOfSatisfying(
            ServiceException.class,
            used -> assertThat(used.errorCode().code()).isEqualTo("eway_bill_number_used"));

    for (String rule : new String[] {"ship_requests_key_once", "replacement_ship_requests_key_once"}) {
      DuplicateKeyException refused = refusedBy(rule);
      assertThat(ShipRequests.usedNumber(refused)).as(rule).isSameAs(refused);
    }
  }

  /** As Spring hands on PostgreSQL's refusal of a value that a unique key holds already. */
  private static DuplicateKeyException refusedBy(String rule) {
    return new DuplicateKeyException(
        "could not write",
        new SQLException("ERROR: duplicate key value violates unique constraint \"" + rule + "\"", "23505"));
  }
}
