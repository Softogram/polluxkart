package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Writes down what an admin did to the catalog. Call it in the transaction that does it. */
@Component
class AdminLog {

  private final ApplicationEventPublisher events;
  private final Clock clock;

  AdminLog(ApplicationEventPublisher events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  void write(UserId admin, AuditedAction action, UUID subject, List<Change> changes) {
    write(admin, action, subject.toString(), changes);
  }

  /** For what the shop has only one of, so the entry has no subject. */
  void write(UserId admin, AuditedAction action, List<Change> changes) {
    write(admin, action, (String) null, changes);
  }

  private void write(
      UserId admin, AuditedAction action, @Nullable String subject, List<Change> changes) {
    events.publishEvent(
        AuditEntry.now(
            clock, Actor.admin(admin), action, subject, changes.toArray(Change[]::new)));
  }
}
