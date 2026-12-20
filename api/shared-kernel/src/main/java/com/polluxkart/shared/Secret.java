package com.polluxkart.shared;

/**
 * A password or a key. It prints as a mask, so it cannot reach a log by being part of something else that
 * is printed.
 *
 * <p>It is a class and not a record on purpose: a record would hand its value to anything that turns
 * records into text or JSON, and a contract between services may not contain a class.
 */
public final class Secret {

  private final String value;

  public Secret(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("a secret cannot be blank");
    }
    this.value = value;
  }

  /** The real value. Call it only where the value is used, such as when connecting. */
  public String reveal() {
    return value;
  }

  @Override
  public String toString() {
    return "[secret]";
  }
}
