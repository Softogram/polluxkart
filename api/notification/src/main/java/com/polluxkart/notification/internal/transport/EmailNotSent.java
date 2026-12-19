package com.polluxkart.notification.internal.transport;

/**
 * The mail service did not take an email. Both services repeat the address in their messages, so this
 * carries only a short reason, and never the error that caused it.
 */
public final class EmailNotSent extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final boolean canWorkLater;

  public EmailNotSent(String reason, boolean canWorkLater) {
    super(reason);
    this.canWorkLater = canWorkLater;
  }

  /** False when this email can never be sent, for example because its address cannot exist. */
  public boolean canWorkLater() {
    return canWorkLater;
  }
}
