package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What a parcel is worth as Rule 138 of the CGST Rules counts it, and from what value the shop asks for its e-way bill
 * (#431). Both are read from the database, by {@code orders.consignment_value} and {@code orders.eway_bill_rule}, which
 * its own rules read too. The design: docs/design/low-level/issue-431-e-way-bills.md.
 *
 * @param value for a sale the order's total, fees and GST included; for a replacement its goods with the GST that the
 *     invoice charged for them
 * @param ewayBillFrom the one setting of the shop, never above the law's Rs 50,000
 */
public record Consignment(Money value, Money ewayBillFrom) {

  public Consignment {
    Objects.requireNonNull(value, "value");
    Objects.requireNonNull(ewayBillFrom, "ewayBillFrom");
  }

  /** From the limit itself, though the rule says "more than": a parcel held on the road costs far more. */
  public boolean needsEwayBill() {
    return value.compareTo(ewayBillFrom) >= 0;
  }

  /**
   * @param number of the e-way bill, as the admin typed and the shop checked it, or none
   * @throws ServiceException {@code eway_bill_needed} for a parcel that needs one, without one
   */
  void requireEwayBill(@Nullable String number) {
    if (number == null && needsEwayBill()) {
      throw new ServiceException(
          OrderErrorCode.EWAY_BILL_NEEDED, "a parcel worth " + value.paise() + " paise needs an e-way bill");
    }
  }
}
