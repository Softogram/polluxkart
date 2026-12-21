package com.polluxkart.identity.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.identity.api.Role;
import com.polluxkart.identity.internal.persistence.Users;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** What the audit log says about accounts. Call it in the transaction that makes the change. */
@Component
class AuditTrail {

  private final Users users;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  AuditTrail(Users users, ApplicationEventPublisher events, Clock clock) {
    this.users = users;
    this.events = events;
    this.clock = clock;
  }

  void ownerDid(AuditedAction action, UserId owner) {
    boolean admin = users.account(owner).role() == Role.ADMIN;
    write(admin ? Actor.admin(owner) : Actor.customer(owner), action, owner);
  }

  /** Somebody who was not signed in. It may have been the owner. */
  void strangerDid(AuditedAction action, @Nullable UserId to) {
    write(Actor.stranger(), action, to);
  }

  void adminDid(UserId admin, AuditedAction action, UserId to, Change... changes) {
    write(Actor.admin(admin), action, to, changes);
  }

  void operatorDid(AuditedAction action, UserId to, Change... changes) {
    write(Actor.operator(), action, to, changes);
  }

  private void write(
      Actor actor, AuditedAction action, @Nullable UserId to, Change... changes) {
    String subject = to == null ? null : to.value().toString();
    events.publishEvent(AuditEntry.now(clock, actor, action, subject, changes));
  }
}
