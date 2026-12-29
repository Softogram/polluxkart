package com.polluxkart.invoice.internal;

import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.ServiceException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an invoice prints about the shop, and the state that decides which GST a sale carries.
 *
 * @param details null in a new shop, where only the state is known. They come together or not at all
 */
public record TaxSettings(IndianState state, @Nullable Details details) {

  /**
   * An invoice number has at most 16 signs (rule 46 of the CGST rules), and {@code /26-27/000123} takes 13 of them.
   */
  public static final String PREFIX = "[A-Z0-9]{1,3}";

  /**
   * @param legalName as on the GST certificate
   * @param prefix what every invoice number begins with
   */
  public record Details(
      String legalName,
      String gstin,
      String addressLine1,
      @Nullable String addressLine2,
      String city,
      String pincode,
      String prefix) {

    public Details {
      Objects.requireNonNull(legalName, "legalName");
      Objects.requireNonNull(gstin, "gstin");
      Objects.requireNonNull(addressLine1, "addressLine1");
      Objects.requireNonNull(city, "city");
      Objects.requireNonNull(pincode, "pincode");
      Objects.requireNonNull(prefix, "prefix");
    }
  }

  /** @param version to send back with a change */
  public record Saved(TaxSettings settings, long version) {}

  public TaxSettings {
    Objects.requireNonNull(state, "state");
  }

  /**
   * What an admin typed in. The form has checked each field alone; this checks what they say together.
   *
   * @throws ServiceException with the code of the first rule that does not hold
   */
  public static TaxSettings typed(IndianState state, Details details) {
    if (state.chargesUtgst()) {
      throw new ServiceException(InvoiceErrorCode.STATE_CHARGES_UTGST, "a shop in " + state);
    }
    // The number itself stays out of the reason, which goes into the log.
    if (!Gstin.hasRightCheckCharacter(details.gstin())) {
      throw new ServiceException(InvoiceErrorCode.GSTIN_MISTYPED, "a wrong check character");
    }
    if (!Gstin.isOf(state, details.gstin())) {
      throw new ServiceException(InvoiceErrorCode.GSTIN_OF_ANOTHER_STATE, "the GSTIN is not one of " + state);
    }
    if (details.prefix().equals(CreditNotes.PREFIX) || details.prefix().equals(Challans.PREFIX)) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_PREFIX_RESERVED, "credit notes or delivery challans begin with it");
    }
    return new TaxSettings(state, details);
  }
}
