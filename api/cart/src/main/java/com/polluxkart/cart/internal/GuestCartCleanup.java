package com.polluxkart.cart.internal;

import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Deletes guest carts that nobody changed for 30 days. They are gone for the shopper already, because an older
 * token counts as none, so this only tidies up.
 */
@Component
class GuestCartCleanup implements Job {

  /** A run stays short. What is left goes in the next one. */
  static final int MOST_IN_A_RUN = 10_000;

  private final Carts carts;

  GuestCartCleanup(Carts carts) {
    this.carts = carts;
  }

  @Override
  public String name() {
    return "guest_cart_cleanup";
  }

  @Override
  public Duration every() {
    return Duration.ofHours(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    return carts.deleteOld(MOST_IN_A_RUN);
  }
}
