package com.polluxkart.identity.api;

public enum AdminOutcome {
  DONE,
  /** Nothing has changed. */
  WAS_ADMIN_ALREADY,
  /** There is none with this address, or it is disabled. */
  NO_ACCOUNT
}
