package com.polluxkart.inventory.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Writes down what an admin did to the stock. Call it in the transaction that does it. */
@Component
class StockLog {

  private final ApplicationEventPublisher events;
  private final Clock clock;

  StockLog(ApplicationEventPublisher events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  void write(UserId admin, AuditedAction action, UUID subject, Change... changes) {
    events.publishEvent(
        AuditEntry.now(clock, Actor.admin(admin), action, subject.toString(), changes));
  }
}
