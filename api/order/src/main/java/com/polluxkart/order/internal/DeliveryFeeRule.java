package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an order pays for delivery: one rule for all of India, which admins change and only the checkout quote
 * applies. Nothing else in the shop works out a delivery fee.
 *
 * @param fee what an order pays for delivery, GST included. Zero means that delivery is free for every order
 * @param freeFrom an order whose goods come to this much or more is delivered free. Null when every order pays the
 *     fee
 */
public record DeliveryFeeRule(Money fee, @Nullable Money freeFrom) {

  /** A new shop's rule: delivery is free for every order, as the checkout said before this rule existed. */
  public static final DeliveryFeeRule FREE = new DeliveryFeeRule(Money.ZERO, null);

  /** Rs 10,000, so that rupees typed twice cannot charge every shopper. The database says the same. */
  public static final long MOST_FEE_PAISE = 10_000_00;

  /** Rs 10 lakh. The database says the same. */
  public static final long MOST_FREE_FROM_PAISE = 10_00_000_00;

  public DeliveryFeeRule {
    Objects.requireNonNull(fee, "fee");
    if (fee.paise() > MOST_FEE_PAISE) {
      throw new IllegalArgumentException("a delivery fee of " + fee.paise() + " paise is above the most");
    }
    if (freeFrom != null && (freeFrom.paise() < 1 || freeFrom.paise() > MOST_FREE_FROM_PAISE)) {
      throw new IllegalArgumentException("free delivery from " + freeFrom.paise() + " paise is out of range");
    }
  }

  /**
   * The fee for an order whose goods come to this much: GST included, after any discount, without the fee.
   *
   * <p>Nothing to deliver costs nothing, and an order of exactly {@link #freeFrom} is delivered free.
   */
  public Money feeFor(Money goods) {
    Objects.requireNonNull(goods, "goods");
    if (goods.equals(Money.ZERO)) {
      return Money.ZERO;
    }
    if (freeFrom != null && goods.compareTo(freeFrom) >= 0) {
      return Money.ZERO;
    }
    return fee;
  }

  /**
   * The value from which delivery is free, to tell the shopper. Null when there is none, and also when the rule
   * charges no fee at all, because then nothing is free from it.
   */
  public @Nullable Money freeFromToTell() {
    return fee.equals(Money.ZERO) ? null : freeFrom;
  }

  /**
   * The rule as it is kept.
   *
   * @param version counts the changes, so that two admins cannot overwrite each other without noticing
   */
  public record Saved(DeliveryFeeRule rule, long version) {

    public Saved {
      Objects.requireNonNull(rule, "rule");
    }
  }
}
