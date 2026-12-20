package com.polluxkart.inventory.internal;

/** Why an admin adjusted a number. */
public enum Cause {
  /** Only takes units away. */
  DAMAGED,
  /** Only takes units away. */
  LOST,
  /** The units on the shelf were counted, and the number was wrong. */
  COUNT_CORRECTION,
  /** Needs a note that says what happened. */
  OTHER;

  public boolean onlyTakesAway() {
    return this == DAMAGED || this == LOST;
  }
}
