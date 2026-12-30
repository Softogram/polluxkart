package com.polluxkart.order.internal;

import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.Tidy;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The number of an e-way bill, which the government's portal gives in twelve digits (#431). An admin types it when
 * shipping a parcel, and the ship request keeps it. The design: docs/design/low-level/issue-431-e-way-bills.md.
 */
final class EwayBillNumber {

  private static final Pattern TWELVE_DIGITS = Pattern.compile("[0-9]{12}");

  private EwayBillNumber() {}

  /** As typed, without spaces and dashes, as a pincode; none when nothing was typed. Not checked. */
  static @Nullable String tidy(@Nullable String typed) {
    return Tidy.digits(typed);
  }

  /**
   * The same, checked.
   *
   * @throws ServiceException {@code eway_bill_number_invalid} unless it is twelve digits
   */
  static @Nullable String checked(@Nullable String typed) {
    String tidy = tidy(typed);
    if (tidy != null && !TWELVE_DIGITS.matcher(tidy).matches()) {
      throw new ServiceException(OrderErrorCode.EWAY_BILL_NUMBER_INVALID, "an e-way bill number has twelve digits");
    }
    return tidy;
  }
}
