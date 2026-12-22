package com.polluxkart.order.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Writes down what an admin did to checkout and orders. Call it in the transaction that does it. */
@Component
class OrderLog {

  private final ApplicationEventPublisher events;
  private final Clock clock;

  OrderLog(ApplicationEventPublisher events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  /** For what belongs to the whole shop, such as the delivery fee, which has no subject. */
  void write(UserId admin, AuditedAction action, Change... changes) {
    events.publishEvent(AuditEntry.now(clock, Actor.admin(admin), action, null, changes));
  }
}
