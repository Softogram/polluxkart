package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
import org.junit.jupiter.api.Test;

/**
 * When a parcel needs an e-way bill (#431). The ids are those of docs/design/test/issue-431-e-way-bills.md.
 */
class ConsignmentTest {

  private static final Money LIMIT = new Money(5_000_000);

  /** U2: from the limit itself, and not one paisa below it. */
  @Test
  void aParcelNeedsOneFromTheLimitItself() {
    assertThat(new Consignment(new Money(5_000_000), LIMIT).needsEwayBill()).isTrue();
    assertThat(new Consignment(new Money(5_000_001), LIMIT).needsEwayBill()).isTrue();
    assertThat(new Consignment(new Money(4_999_999), LIMIT).needsEwayBill()).isFalse();
    assertThat(new Consignment(Money.ZERO, LIMIT).needsEwayBill()).isFalse();
    assertThat(new Consignment(new Money(100), new Money(100)).needsEwayBill()).as("a lower limit").isTrue();
  }

  /** U2: a parcel that needs one is refused without one, and nothing else is. */
  @Test
  void onlyAParcelThatNeedsOneIsRefusedWithoutOne() {
    Consignment above = new Consignment(new Money(5_000_000), LIMIT);
    assertThatThrownBy(() -> above.requireEwayBill(null))
        .isInstanceOfSatisfying(
            ServiceException.class, refused -> assertThat(refused.errorCode().code()).isEqualTo("eway_bill_needed"));
    above.requireEwayBill("431000000001");

    Consignment below = new Consignment(new Money(4_999_999), LIMIT);
    below.requireEwayBill(null);
    below.requireEwayBill("431000000001");
  }
}
