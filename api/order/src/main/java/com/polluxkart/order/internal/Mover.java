package com.polluxkart.order.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.shared.UserId;
import org.jspecify.annotations.Nullable;

/**
 * Whoever moves an order from one status to the next, as its history writes it.
 *
 * @param user always there for the shopper and an admin, and never for the shop
 */
public record Mover(Kind kind, @Nullable UserId user) {

  public enum Kind {
    /** The shopper of the order. */
    SHOPPER,
    ADMIN,
    /** The shop itself: a job, or a listener of a payment. */
    SYSTEM
  }

  public Mover {
    if (kind == null) {
      throw new IllegalArgumentException("a mover has a kind");
    }
    if ((kind == Kind.SYSTEM) != (user == null)) {
      throw new IllegalArgumentException(kind + (kind == Kind.SYSTEM ? " has no account" : " needs an account"));
    }
  }

  public static Mover shopper(UserId user) {
    return new Mover(Kind.SHOPPER, user);
  }

  public static Mover admin(UserId user) {
    return new Mover(Kind.ADMIN, user);
  }

  public static Mover shop() {
    return new Mover(Kind.SYSTEM, null);
  }

  /** Who did it, in the words of the audit log. */
  Actor actor() {
    return switch (kind) {
      case SHOPPER -> Actor.customer(user);
      case ADMIN -> Actor.admin(user);
      case SYSTEM -> new Actor(Actor.Kind.SHOP, null);
    };
  }
}
