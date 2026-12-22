package com.polluxkart.audit.api;

import com.polluxkart.shared.UserId;
import java.util.List;

/** Audit's part of a shopper's copy of their data (#166). */
public interface AuditHistoryApi {

  /**
   * Every entry about the person's account or done by them, the newest first. Who else did something, and
   * which other account it was done to, never leaves this service: an entry says only "an admin" or "another
   * account".
   */
  List<PersonalEntry> historyOf(UserId user);
}
