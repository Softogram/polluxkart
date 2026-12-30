package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.ServiceException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * The number of an e-way bill as an admin types it (#431). The ids are those of
 * docs/design/test/issue-431-e-way-bills.md.
 */
class EwayBillNumberTest {

  /** U1: spaces and dashes are taken out, and twelve digits are kept. */
  @Test
  void twelveDigitsAreKeptWithoutSpaces() {
    assertThat(EwayBillNumber.checked("431000000001")).isEqualTo("431000000001");
    assertThat(EwayBillNumber.checked(" 4310 0000 0001 ")).isEqualTo("431000000001");
    assertThat(EwayBillNumber.checked("4310-0000-0001")).isEqualTo("431000000001");
    assertThat(EwayBillNumber.tidy("4310 0000 0001")).isEqualTo("431000000001");
  }

  /** U1: nothing typed is no number. */
  @Test
  void anEmptyFieldIsNoNumber() {
    assertThat(EwayBillNumber.checked(null)).isNull();
    assertThat(EwayBillNumber.checked("")).isNull();
    assertThat(EwayBillNumber.checked("   ")).isNull();
    assertThat(EwayBillNumber.tidy(" ")).isNull();
  }

  /** U1: anything but twelve digits is refused, and tidy alone checks nothing. */
  @Test
  void anythingElseIsRefused() {
    for (String typed : Arrays.asList("43100000001", "4310000000012", "43100000000A", "४३१०००००००१२", "431000000001.")) {
      assertThatThrownBy(() -> EwayBillNumber.checked(typed))
          .as(typed)
          .isInstanceOfSatisfying(
              ServiceException.class,
              refused -> assertThat(refused.errorCode().code()).isEqualTo("eway_bill_number_invalid"));
    }
    assertThat(EwayBillNumber.tidy("4310 A")).isEqualTo("4310A");
  }
}
