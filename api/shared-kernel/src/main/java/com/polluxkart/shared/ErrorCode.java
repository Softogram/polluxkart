package com.polluxkart.shared;

/** One failure a service can report. Each service lists its own in an enum that implements this. */
public interface ErrorCode {

  /** The stable name sent to clients, such as {@code price_changed}. It never changes meaning. */
  String code();

  ErrorCategory category();

  /** A short English summary, the same every time this failure happens. */
  String title();
}
