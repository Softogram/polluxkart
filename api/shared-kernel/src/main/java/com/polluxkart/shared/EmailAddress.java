package com.polluxkart.shared;

import java.util.regex.Pattern;

/**
 * Where a person gets their emails. It prints as a mask, because an address tells who somebody is and may
 * not reach a log.
 *
 * <p>It accepts what a browser's email field accepts, with a dot after the at sign. Whether somebody reads
 * the emails there is known only once they click on a link in one.
 */
public record EmailAddress(String value) {

  private static final int LONGEST = 254;

  private static final Pattern FORM =
      Pattern.compile(
          "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9-]{1,63}(\\.[A-Za-z0-9-]{1,63})+");

  public EmailAddress {
    if (!isValid(value)) {
      // The value stays out of the message, which can end up in a log.
      throw new IllegalArgumentException("not an email address");
    }
  }

  public static boolean isValid(String value) {
    return value != null && value.length() <= LONGEST && FORM.matcher(value).matches();
  }

  @Override
  public String toString() {
    return "[email address]";
  }
}
