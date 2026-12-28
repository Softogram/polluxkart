package com.polluxkart.invoice.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Writes down what an admin did to the tax settings, or took out for the accountant. Call it in a transaction. */
@Component
class InvoiceLog {

  private final ApplicationEventPublisher events;
  private final Clock clock;

  InvoiceLog(ApplicationEventPublisher events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  /** There is one shop, so an entry has no subject. */
  void write(UserId admin, AuditedAction action, List<Change> changes) {
    events.publishEvent(
        AuditEntry.now(clock, Actor.admin(admin), action, null, changes.toArray(Change[]::new)));
  }
}
