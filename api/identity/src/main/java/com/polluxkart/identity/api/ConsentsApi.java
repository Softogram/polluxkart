package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;

/** What each shopper agrees to now. */
public interface ConsentsApi {

  /**
   * Whether the shopper agrees to this now. Ask it right before each message and keep no copy of the
   * answer, so that a "stop" counts at once.
   *
   * @return false for somebody who never agreed, and for somebody who stopped
   */
  boolean holds(UserId user, ConsentPurpose purpose);
}
