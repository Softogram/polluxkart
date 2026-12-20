package com.polluxkart.shared;

import java.util.Objects;
import java.util.UUID;

/** Identifies a person with an account. It is shared because audit records who acted, without depending on identity. */
public record UserId(UUID value) {

  public UserId {
    Objects.requireNonNull(value, "value");
  }
}
