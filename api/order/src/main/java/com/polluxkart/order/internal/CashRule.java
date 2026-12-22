package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * When an order may be paid in cash to the courier, beyond the delivery area that offers it (#327): one rule for the
 * whole shop, which admins change and only the checkout quote applies. The database says the same of every range.
 *
 * @param mostTotal the most that one order may cost when it is paid in cash, every fee included
 * @param openOrdersMost how many orders paid in cash one shopper may have on their way at once, the new one included
 * @param fee what paying in cash adds to an order, GST included. Zero for none
 */
public record CashRule(Money mostTotal, int openOrdersMost, Money fee) {

  /** Rs 1. */
  public static final long LEAST_MOST_TOTAL_PAISE = 1_00;

  /** Rs 1,99,999.99, below what the law forbids for one transaction. */
  public static final long MOST_MOST_TOTAL_PAISE = 1_99_999_99;

  public static final int MOST_OPEN_ORDERS = 10;

  /** Rs 1,000, so that rupees typed twice cannot charge every shopper. */
  public static final long MOST_FEE_PAISE = 1_000_00;

  /**
   * Rs 2 lakh. India's income tax law forbids taking this much or more in cash for one transaction, or from one person
   * in a day (section 269ST of the Income-tax Act, 1961), so what one shopper can owe in cash at once stays below it.
   */
  public static final long LAW_PAISE = 2_00_000_00;

  /** A new shop's rule: the recommended answers of the questions on #134 (delegated choice, 2026-12-22). */
  public static final CashRule NEW_SHOP = new CashRule(new Money(50_000_00), 2, Money.ZERO);

  /**
   * @throws IllegalArgumentException for a part out of its range
   * @throws ReachesTheLaw when the open orders of one shopper could together reach {@link #LAW_PAISE}
   */
  public CashRule {
    Objects.requireNonNull(mostTotal, "mostTotal");
    Objects.requireNonNull(fee, "fee");
    if (mostTotal.paise() < LEAST_MOST_TOTAL_PAISE || mostTotal.paise() > MOST_MOST_TOTAL_PAISE) {
      throw new IllegalArgumentException("a highest total in cash of " + mostTotal.paise() + " paise is out of range");
    }
    if (openOrdersMost < 1 || openOrdersMost > MOST_OPEN_ORDERS) {
      throw new IllegalArgumentException("a most of " + openOrdersMost + " open orders in cash is out of range");
    }
    if (fee.paise() > MOST_FEE_PAISE) {
      throw new IllegalArgumentException("a fee for cash of " + fee.paise() + " paise is above the most");
    }
    // At most Rs 1,99,999.99 times 10, far inside a long.
    if (mostTotal.paise() * openOrdersMost >= LAW_PAISE) {
      throw new ReachesTheLaw(mostTotal, openOrdersMost);
    }
  }

  /** The fee for paying in cash for goods of this value. Nothing on sale, nothing to deliver, no fee. */
  public Money feeFor(Money goods) {
    Objects.requireNonNull(goods, "goods");
    return goods.equals(Money.ZERO) ? Money.ZERO : fee;
  }

  /** The highest total and the most of open orders that would let one shopper owe the law's amount at once. */
  public static final class ReachesTheLaw extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    ReachesTheLaw(Money mostTotal, int openOrdersMost) {
      super(
          openOrdersMost
              + " open orders of "
              + mostTotal.paise()
              + " paise could reach "
              + LAW_PAISE
              + " paise in cash at once");
    }
  }

  /**
   * The rule as it is kept.
   *
   * @param version counts the changes, so that two admins cannot overwrite each other without noticing
   */
  public record Saved(CashRule rule, long version) {

    public Saved {
      Objects.requireNonNull(rule, "rule");
    }
  }
}
