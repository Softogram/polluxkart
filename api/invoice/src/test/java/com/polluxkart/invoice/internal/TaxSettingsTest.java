package com.polluxkart.invoice.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.ServiceException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class TaxSettingsTest {

  @Test
  void aShopWithTheNumberOfItsStateIsTaken() {
    Details details = details("09AAAAA0000A1Z0");

    TaxSettings settings = TaxSettings.typed(IndianState.UTTAR_PRADESH, details);

    assertThat(settings.state()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(settings.details()).isEqualTo(details);
  }

  @Test
  void aMistypedNumberIsRefusedAndNotRepeatedInTheReason() {
    assertThat(refusalOf(IndianState.UTTAR_PRADESH, "09AAAAA0000A1Z1")).isEqualTo(InvoiceErrorCode.GSTIN_MISTYPED);
    assertThatThrownBy(() -> TaxSettings.typed(IndianState.UTTAR_PRADESH, details("09AAAAA0000A1Z1")))
        .hasMessageNotContaining("09AAAAA");
  }

  @Test
  void theNumberOfAnotherStateIsRefusedAndNotRepeatedInTheReason() {
    assertThat(refusalOf(IndianState.KARNATAKA, "09AAAAA0000A1Z0"))
        .isEqualTo(InvoiceErrorCode.GSTIN_OF_ANOTHER_STATE);
    assertThatThrownBy(() -> TaxSettings.typed(IndianState.KARNATAKA, details("09AAAAA0000A1Z0")))
        .hasMessageNotContaining("09AAAAA");
  }

  /** In each other state and territory the shop can be registered, with a number of there. */
  @ParameterizedTest
  @EnumSource(IndianState.class)
  void aTerritoryThatChargesUtgstIsRefusedWithARightNumberToo(IndianState state) {
    String first14 = state.gstCode() + "AAAAA0000A1Z";
    String gstin = first14 + Gstin.checkCharacterOf(first14);

    assertThat(refusalOf(state, gstin)).isEqualTo(state.chargesUtgst() ? InvoiceErrorCode.STATE_CHARGES_UTGST : null);
  }

  @ParameterizedTest
  @ValueSource(strings = {"P", "PK", "PK1", "007"})
  void aPrefixHasOneToThreeLettersAndDigits(String prefix) {
    assertThat(prefix).matches(TaxSettings.PREFIX);
    assertThat((prefix + "/26-27/000123").length()).isLessThanOrEqualTo(16);
  }

  /**
   * Y3 of #157 and D11 of #434: the numbers of credit notes begin with CN, and those of delivery challans with DC. No two
   * series may meet.
   */
  @ParameterizedTest
  @ValueSource(strings = {"CN", "DC"})
  void thePrefixesOfTheOtherPapersAreRefused(String prefix) {
    var before = details("09AAAAA0000A1Z0");
    var details =
        new Details(before.legalName(), before.gstin(), before.addressLine1(), null, before.city(), before.pincode(), prefix);

    assertThatThrownBy(() -> TaxSettings.typed(IndianState.UTTAR_PRADESH, details))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_PREFIX_RESERVED));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "PKRT", "pk", "P K", "P/K", "P-K", "प"})
  void anyOtherPrefixIsRefused(String prefix) {
    assertThat(prefix).doesNotMatch(TaxSettings.PREFIX);
  }

  /**
   * The website puts each at the field that its code begins with. The others refuse to issue an invoice (#155) or a
   * delivery challan (#434), or to hand out the PDF of an invoice (#156), of a credit note (#388) or of a challan.
   */
  @Test
  void everyCodeBeginsWithItsField() {
    assertThat(Arrays.stream(InvoiceErrorCode.values()).map(InvoiceErrorCode::code))
        .allMatch(
            code ->
                code.matches(
                    "(state|gstin|signature|invoice_prefix)_.+|invoice_(settings|state|numbers|taken)_.+"
                        + "|(invoice|credit_note|challan)_(not_found|unavailable)"));
  }

  private static ErrorCode refusalOf(IndianState state, String gstin) {
    try {
      TaxSettings.typed(state, details(gstin));
      return null;
    } catch (ServiceException refused) {
      return refused.errorCode();
    }
  }

  private static Details details(String gstin) {
    return new Details("Example Traders", gstin, "1 Example Road", null, "Lucknow", "226001", "PK");
  }
}
