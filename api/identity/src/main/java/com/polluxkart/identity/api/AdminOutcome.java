package com.polluxkart.identity.api;

public enum AdminOutcome {
  DONE,
  /** Nothing has changed, because it was so already. */
  NOTHING_TO_DO,
  /** There is no account with this address, or it is disabled. */
  NO_ACCOUNT
}
