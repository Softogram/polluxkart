package com.polluxkart.inventory.internal;

import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.ServiceException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One state or union territory, and what shoppers there read about delivery.
 *
 * @param fewestDays from the order to the door, only with {@link ZoneRule#IN_DAYS}
 * @param mostDays never fewer than fewestDays, and at most {@link #MOST_DAYS}
 * @param version counts the changes, so that two admins cannot overwrite each other without noticing
 * @param pincodes how many pincodes of the directory belong to it
 */
public record DeliveryZone(
    IndianState state,
    ZoneRule rule,
    @Nullable Integer fewestDays,
    @Nullable Integer mostDays,
    long version,
    int pincodes) {

  /** A promise of more than a month would be no promise. */
  public static final int MOST_DAYS = 30;

  /**
   * Refuses days that do not fit the rule, before the database does, so that an admin reads what is wrong.
   */
  static void mustFit(ZoneRule rule, @Nullable Integer fewestDays, @Nullable Integer mostDays) {
    boolean fits =
        rule == ZoneRule.IN_DAYS
            ? fewestDays != null
                && mostDays != null
                && 1 <= fewestDays
                && fewestDays <= mostDays
                && mostDays <= MOST_DAYS
            : fewestDays == null && mostDays == null;
    if (!fits) {
      throw new ServiceException(
          InventoryErrorCode.DAYS_DO_NOT_FIT,
          rule + " with " + fewestDays + " to " + mostDays + " days");
    }
  }

  boolean isAlready(ZoneRule otherRule, @Nullable Integer otherFewest, @Nullable Integer otherMost) {
    return rule == otherRule
        && Objects.equals(fewestDays, otherFewest)
        && Objects.equals(mostDays, otherMost);
  }

  /** As the audit log keeps it, such as "2 to 4", or null when there are no days. */
  @Nullable String days() {
    return fewestDays == null ? null : fewestDays + " to " + mostDays;
  }
}
