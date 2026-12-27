package com.polluxkart.order.api;

import java.util.Objects;

/**
 * An order that stands in the way when its shopper wants to delete their account (#167).
 *
 * @param number such as PK2612-00042
 */
public record UnfinishedOrder(String number, Reason reason) {

  public UnfinishedOrder {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(reason, "reason");
  }

  /** What it waits for. The website has a sentence for each. */
  public enum Reason {
    /** Its payment. The shopper can pay or cancel it, and it cancels itself when its time runs out. */
    NOT_PAID,
    /** Its parcel. */
    NOT_DELIVERED,
    /** The shopper is sending it back. */
    COMING_BACK,
    /** The shop owes the shopper its money, or a part of it. */
    MONEY_COMING_BACK
  }
}
