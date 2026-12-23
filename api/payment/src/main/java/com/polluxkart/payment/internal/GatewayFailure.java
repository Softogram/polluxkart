package com.polluxkart.payment.internal;

import java.util.Objects;

/**
 * Razorpay did not do what was asked. It carries the kind only: never Razorpay's own words, which may change, nor
 * anything that was sent.
 */
public class GatewayFailure extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** Why, as an attempt keeps it. */
  public enum Kind {
    /** No answer within the time to answer. */
    TIMED_OUT,
    /** No connection within the time to connect, or the connection was lost. */
    UNREACHABLE,
    /** 429 or 5xx: Razorpay may do it a moment later. */
    BUSY,
    /** Another 4xx, such as a wrong key: a mistake of ours. */
    REFUSED,
    /** An answer that was not what was asked: another amount, currency or status, or no order at all. */
    UNEXPECTED
  }

  private final Kind kind;

  public GatewayFailure(Kind kind, String logMessage) {
    this(kind, logMessage, null);
  }

  public GatewayFailure(Kind kind, String logMessage, Throwable cause) {
    super(logMessage, cause);
    this.kind = Objects.requireNonNull(kind, "kind");
  }

  public Kind kind() {
    return kind;
  }
}
