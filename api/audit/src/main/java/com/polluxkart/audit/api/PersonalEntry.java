package com.polluxkart.audit.api;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One entry of the audit log, as the person whose data it is may read it.
 *
 * @param subject the id of what it was done to, only when that is no account. Null otherwise
 * @param changes what was different afterwards. Its values are never personal (see {@link AuditedField})
 */
public record PersonalEntry(
    Instant happenedAt,
    AuditedAction action,
    By by,
    About about,
    @Nullable String subject,
    List<AuditEntry.Change> changes) {

  public PersonalEntry {
    changes = List.copyOf(changes);
  }

  /** Who did it, without naming anybody else. */
  public enum By {
    THEM,
    AN_ADMIN,
    /** A signed-in shopper who is not them. Nothing in the shop lets that happen today. */
    ANOTHER_SHOPPER,
    STRANGER,
    SHOP,
    OPERATOR
  }

  /** What it was done to. */
  public enum About {
    THEIR_ACCOUNT,
    /** Somebody else's account, such as one that an admin disabled. Its id is not given. */
    ANOTHER_ACCOUNT,
    /** Something that is no account, such as a product. Its id is the subject. */
    OTHER,
    NOTHING
  }
}
