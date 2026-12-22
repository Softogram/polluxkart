package com.polluxkart.notification.api;

/** Why an address gets no email from us. The names are kept in the table, so they never change. */
public enum SuppressionReason {
  /** The mailbox does not exist, or no longer. */
  BOUNCE,
  /** Its owner called an email of ours spam. */
  COMPLAINT
}
