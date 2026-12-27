package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Who buys, and where their orders go. What it answers is a copy: the shopper may change it later. */
public interface ShoppersApi {

  /**
   * How to reach them now.
   *
   * @return null when they deleted their account (#167), so that nobody can be told anything any more
   */
  @Nullable Contact contactOf(UserId user);

  /**
   * One of this shopper's own addresses.
   *
   * @return null when they have no such address, also when it is somebody else's
   */
  @Nullable DeliveryAddress addressOf(UserId user, UUID address);
}
