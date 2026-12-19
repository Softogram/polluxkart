package com.polluxkart.identity.api;

import org.jspecify.annotations.Nullable;

/** Who a shopper or an admin is. */
public interface IdentityApi {

  /**
   * Finds out who a session belongs to. Ask for every request, and never keep the answer: somebody may
   * sign out, or lose the right to the admin area, a moment later.
   *
   * @return null when nobody is signed in with it, or no longer
   */
  @Nullable SignedInUser whoIs(SessionToken session);
}
