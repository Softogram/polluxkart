package com.polluxkart.audit.api;

import com.polluxkart.shared.UserId;
import org.jspecify.annotations.Nullable;

/**
 * Who did something.
 *
 * @param user always there for an admin and a customer, and never for the others
 */
public record Actor(Kind kind, @Nullable UserId user) {

  public enum Kind {
    ADMIN,
    CUSTOMER,
    /** Somebody who was not signed in. */
    STRANGER,
    /** The shop itself, such as a job that runs every hour. */
    SHOP,
    /** A person with access to the server, who ran one of our commands there. */
    OPERATOR
  }

  public Actor {
    boolean hasAccount = kind == Kind.ADMIN || kind == Kind.CUSTOMER;
    if (hasAccount != (user != null)) {
      throw new IllegalArgumentException(
          kind + (hasAccount ? " needs a user" : " has no user"));
    }
  }

  public static Actor admin(UserId user) {
    return new Actor(Kind.ADMIN, user);
  }

  public static Actor customer(UserId user) {
    return new Actor(Kind.CUSTOMER, user);
  }

  public static Actor operator() {
    return new Actor(Kind.OPERATOR, null);
  }

  public static Actor stranger() {
    return new Actor(Kind.STRANGER, null);
  }
}
