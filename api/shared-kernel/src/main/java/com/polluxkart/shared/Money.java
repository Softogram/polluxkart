package com.polluxkart.shared;

import java.math.BigDecimal;

/**
 * An amount in Indian rupees, held as a whole number of paise (one hundredth of a rupee).
 *
 * <p>It is never negative: a refund or a discount is a positive amount with its own name. Nothing here
 * rounds, because a rounding rule belongs to the calculation that needs it, such as tax.
 */
public record Money(long paise) implements Comparable<Money> {

  public static final Money ZERO = new Money(0);

  public Money {
    if (paise < 0) {
      throw new IllegalArgumentException("money cannot be negative: " + paise + " paise");
    }
  }

  /** Reads an amount such as 999.50, and refuses one with a fraction of a paisa. */
  public static Money ofRupees(BigDecimal rupees) {
    try {
      return new Money(rupees.movePointRight(2).longValueExact());
    } catch (ArithmeticException e) {
      throw new IllegalArgumentException("not a whole number of paise: " + rupees + " rupees", e);
    }
  }

  public Money plus(Money other) {
    return new Money(Math.addExact(paise, other.paise));
  }

  public Money minus(Money other) {
    return new Money(Math.subtractExact(paise, other.paise));
  }

  public Money times(int quantity) {
    return new Money(Math.multiplyExact(paise, quantity));
  }

  /** Such as 1,18,000.00, with the Indian grouping of lakhs and crores, and always with its paise. */
  public String grouped() {
    // The last three digits stand together, and every two before them.
    String rupees = Long.toString(paise / 100).replaceAll("(?<=[0-9])(?=([0-9]{2})*[0-9]{3}$)", ",");
    return "%s.%02d".formatted(rupees, paise % 100);
  }

  @Override
  public int compareTo(Money other) {
    return Long.compare(paise, other.paise);
  }
}
