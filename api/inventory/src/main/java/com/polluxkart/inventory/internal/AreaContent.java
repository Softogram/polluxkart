package com.polluxkart.inventory.internal;

import com.polluxkart.shared.ServiceException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an admin says about a delivery area: its name, what it covers, and what shoppers there read.
 *
 * @param fewestDays from the order to the door, only with {@link DeliveryRule#IN_DAYS}
 * @param mostDays never fewer than fewestDays, and at most {@link #MOST_DAYS}
 * @param cashOnDelivery whether shoppers there may pay the courier in cash. Only where the shop delivers
 */
public record AreaContent(
    String name,
    AreaParts parts,
    DeliveryRule rule,
    @Nullable Integer fewestDays,
    @Nullable Integer mostDays,
    boolean cashOnDelivery) {

  /** A promise of more than a month would be no promise. */
  public static final int MOST_DAYS = 30;

  /** The name of the last area, which nobody can change. */
  public static final String EVERYWHERE_ELSE = "Everywhere else";

  /**
   * Refuses days and cash on delivery that do not fit the rule, before the database does, so that an admin
   * reads what is wrong.
   */
  void mustFit() {
    boolean daysFit =
        rule == DeliveryRule.IN_DAYS
            ? fewestDays != null
                && mostDays != null
                && 1 <= fewestDays
                && fewestDays <= mostDays
                && mostDays <= MOST_DAYS
            : fewestDays == null && mostDays == null;
    if (!daysFit) {
      throw new ServiceException(
          InventoryErrorCode.DAYS_DO_NOT_FIT, rule + " with " + fewestDays + " to " + mostDays + " days");
    }
    if (cashOnDelivery && rule != DeliveryRule.IN_DAYS) {
      throw new ServiceException(InventoryErrorCode.CASH_NEEDS_DELIVERY, "cash on delivery with " + rule);
    }
  }

  /** As the audit log keeps them, such as "2 to 4", or null when there are no days. */
  @Nullable String days() {
    return fewestDays == null ? null : fewestDays + " to " + mostDays;
  }

  /** The same promise to shoppers, whatever the name and the parts. */
  boolean promisesTheSameAs(AreaContent other) {
    return rule == other.rule
        && Objects.equals(fewestDays, other.fewestDays)
        && Objects.equals(mostDays, other.mostDays)
        && cashOnDelivery == other.cashOnDelivery;
  }
}
