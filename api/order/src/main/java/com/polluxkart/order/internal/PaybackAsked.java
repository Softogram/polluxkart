package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What an admin says the shop sent back of a returned order's cash, after it left the shop's bank (#402): the amount,
 * the way, where it went and the bank's reference. Where it went is the shopper's personal data, so no message of
 * this class names it.
 *
 * <p>The spaces at the ends of each field are dropped, and the IFSC and the reference are taken in capitals. The
 * request checked the forms before, and answered {@code validation_failed} with the field; the database checks them
 * again ({@code cash_paybacks_in_form}).
 *
 * @param upiId for {@link PaybackWay#UPI} alone, such as name@bank
 * @param accountNumber for {@link PaybackWay#BANK_TRANSFER} alone, 9 to 18 digits
 * @param ifsc for {@link PaybackWay#BANK_TRANSFER} alone, such as SBIN0001234
 * @param reference the number that the shop's bank gave the payment, such as a UTR
 */
public record PaybackAsked(
    Money amount,
    PaybackWay way,
    @Nullable String upiId,
    @Nullable String accountNumber,
    @Nullable String ifsc,
    String reference) {

  /** 2 to 64 letters, digits, dots, dashes or underscores, an @, and 2 to 64 letters or digits. */
  public static final String UPI_ID = "[A-Za-z0-9._-]{2,64}@[A-Za-z0-9]{2,64}";

  /** 9 to 18 digits. */
  public static final String ACCOUNT_NUMBER = "[0-9]{9,18}";

  /** 4 letters, a 0, and 6 letters or digits, in capitals. */
  public static final String IFSC = "[A-Z]{4}0[A-Z0-9]{6}";

  /** 6 to 35 letters or digits, in capitals. */
  public static final String REFERENCE = "[A-Z0-9]{6,35}";

  private static final Pattern UPI_ID_FORM = Pattern.compile(UPI_ID);
  private static final Pattern ACCOUNT_NUMBER_FORM = Pattern.compile(ACCOUNT_NUMBER);
  private static final Pattern IFSC_FORM = Pattern.compile(IFSC);
  private static final Pattern REFERENCE_FORM = Pattern.compile(REFERENCE);

  /**
   * @throws IllegalArgumentException for an amount of nothing, a field that is not in its form, a field of the way
   *     that is missing, or one of the other way. It names the field, never what was typed
   */
  public PaybackAsked {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(way, "way");
    Objects.requireNonNull(reference, "reference");
    if (amount.paise() <= 0) {
      throw new IllegalArgumentException("a payback gives back more than nothing");
    }
    upiId = upiId == null ? null : upiId.strip();
    accountNumber = accountNumber == null ? null : accountNumber.strip();
    ifsc = ifsc == null ? null : ifsc.strip().toUpperCase(Locale.ROOT);
    reference = reference.strip().toUpperCase(Locale.ROOT);
    if (way == PaybackWay.UPI) {
      mustBe("upiId", upiId, UPI_ID_FORM);
      mustBeAbsent("accountNumber", accountNumber);
      mustBeAbsent("ifsc", ifsc);
    } else {
      mustBeAbsent("upiId", upiId);
      mustBe("accountNumber", accountNumber, ACCOUNT_NUMBER_FORM);
      mustBe("ifsc", ifsc, IFSC_FORM);
    }
    mustBe("reference", reference, REFERENCE_FORM);
  }

  private static void mustBe(String field, @Nullable String value, Pattern form) {
    if (value == null || !form.matcher(value).matches()) {
      throw new IllegalArgumentException("the field " + field + " is missing or not in its form");
    }
  }

  private static void mustBeAbsent(String field, @Nullable String value) {
    if (value != null) {
      throw new IllegalArgumentException("the field " + field + " belongs to the other way");
    }
  }
}
