package com.polluxkart.audit.api;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

/**
 * Who did what, and when. It is kept for years and can never be changed or deleted, so it holds ids and
 * never the name, the address or the phone number of a person, or anything that a shopper typed.
 *
 * <p>Publish it as an event, in the transaction that makes the change:
 *
 * <pre>{@code
 * events.publishEvent(AuditEntry.now(clock, Actor.admin(admin), AuditedAction.USER_MADE_ADMIN, user));
 * }</pre>
 *
 * Then it is written if the change is saved, and only then, also when the server stops in between.
 *
 * @param id makes sure that an event that is delivered twice is written once
 * @param subject the id of what it was done to, or null when there is none
 * @param changes what was different afterwards, where that is worth knowing
 * @param requestId leads to the log lines, and is null for what no request caused
 */
public record AuditEntry(
    UUID id,
    Instant happenedAt,
    Actor actor,
    AuditedAction action,
    @Nullable String subject,
    List<Change> changes,
    @Nullable String requestId) {

  /**
   * @param before null when there was nothing
   * @param after null when nothing is left
   */
  public record Change(AuditedField field, @Nullable String before, @Nullable String after) {}

  public static AuditEntry now(
      Clock clock, Actor actor, AuditedAction action, @Nullable String subject, Change... changes) {
    return new AuditEntry(
        UUID.randomUUID(),
        clock.instant(),
        actor,
        action,
        subject,
        List.of(changes),
        MDC.get("requestId"));
  }
}
