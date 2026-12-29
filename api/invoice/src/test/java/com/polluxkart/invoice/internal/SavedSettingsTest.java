package com.polluxkart.invoice.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.shared.IndianState;
import org.junit.jupiter.api.Test;

/**
 * What an invoice needs, and what every page shows (#171), of one moment of the settings. Row U1 of
 * docs/design/test/issue-171-seller-details-footer.md. Every value is made up.
 */
class SavedSettingsTest {

  private static final Details DETAILS =
      new Details("Example Traders", "09AAAAA0000A1Z0", "1 Example Road", null, "Lucknow", "226001", "PK");
  private static final Contact CONTACT =
      new Contact("care@example.com", "9876543210", "Asha Example", "Proprietor");
  private static final Signature SIGNATURE = new Signature("ab".repeat(32), 1);
  private static final Signature NO_SIGNATURE = new Signature(null, 0);

  @Test
  void aPageShowsTheSellerOnlyWithTheDetailsAndTheContact() {
    assertThat(saved(null, NO_SIGNATURE, null).shown()).isNull();
    assertThat(saved(DETAILS, SIGNATURE, null).shown()).isNull();
    assertThat(saved(null, SIGNATURE, CONTACT).shown()).isNull();

    assertThat(saved(DETAILS, NO_SIGNATURE, CONTACT).shown())
        .as("without a signature")
        .isEqualTo(new ShownSeller(IndianState.UTTAR_PRADESH, DETAILS, CONTACT));
  }

  @Test
  void anInvoiceNeedsTheDetailsAndTheSignatureAndNoContact() {
    assertThat(saved(DETAILS, SIGNATURE, null).complete()).isTrue();
    assertThat(saved(DETAILS, NO_SIGNATURE, CONTACT).complete()).isFalse();
    assertThat(saved(null, SIGNATURE, CONTACT).complete()).isFalse();
  }

  private static SavedSettings saved(Details details, Signature signature, Contact contact) {
    return new SavedSettings(
        new TaxSettings.Saved(new TaxSettings(IndianState.UTTAR_PRADESH, details), 3),
        signature,
        new Contact.Saved(contact, 2));
  }
}
