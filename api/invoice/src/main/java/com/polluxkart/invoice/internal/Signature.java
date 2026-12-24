package com.polluxkart.invoice.internal;

import org.jspecify.annotations.Nullable;

/**
 * What is known of the picture of the signature without opening it. The picture itself is given out only to an admin,
 * because whoever has it could sign as the shop.
 *
 * @param sha256 names the picture without showing it. Null while there is none
 * @param version to send back with a new picture
 */
public record Signature(@Nullable String sha256, long version) {

  public boolean isThere() {
    return sha256 != null;
  }
}
