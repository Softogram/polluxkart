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

  @Override
  public int compareTo(Money other) {
    return Long.compare(paise, other.paise);
  }
}
