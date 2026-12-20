package com.polluxkart.catalog.internal;

import org.springframework.dao.OptimisticLockingFailureException;

/** For what two admins can change at the same time. Each change of it counts its version up. */
final class Versions {

  private Versions() {}

  /** Somebody else may have saved after this admin opened the form, and must not be undone. */
  static void mustBeTheNewest(long version, long newest) {
    if (version != newest) {
      throw new OptimisticLockingFailureException(
          "the form shows version " + version + ", and the newest is " + newest);
    }
  }
}
