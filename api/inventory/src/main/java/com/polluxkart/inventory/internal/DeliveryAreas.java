package com.polluxkart.inventory.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.persistence.DeliveryZones;
import com.polluxkart.inventory.internal.persistence.Pincodes;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where the shop delivers and how long it takes. Admins say it for each zone, and shoppers and checkout ask
 * it for a pincode. Nothing here makes up a number: every day that a shopper reads, an admin typed.
 */
@Service
public class DeliveryAreas implements InventoryApi {

  private final Pincodes pincodes;
  private final DeliveryZones zones;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  DeliveryAreas(
      Pincodes pincodes,
      DeliveryZones zones,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.pincodes = pincodes;
    this.zones = zones;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  @Override
  public DeliveryEstimate deliveryEstimate(Pincode pincode) {
    return pincodes.estimateFor(pincode);
  }

  /** All 36, each with the number of its pincodes. */
  public List<DeliveryZone> zones() {
    return zones.all();
  }

  /**
   * What shoppers of a zone read from now on. A save that changes nothing leaves no trace.
   *
   * @param version of the zone that the admin saw. Somebody else may have changed it since
   */
  public void changeZone(
      UserId admin,
      IndianState state,
      long version,
      ZoneRule rule,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays) {
    DeliveryZone.mustFit(rule, fewestDays, mostDays);
    transaction.executeWithoutResult(
        status -> {
          DeliveryZone before = zones.hold(state);
          if (before.version() != version) {
            throw new OptimisticLockingFailureException(
                "the form shows version " + version + ", and the newest is " + before.version());
          }
          if (before.isAlready(rule, fewestDays, mostDays)) {
            return;
          }
          zones.change(state, rule, fewestDays, mostDays);
          var after = new DeliveryZone(state, rule, fewestDays, mostDays, version + 1, before.pincodes());
          List<Change> changes = new ArrayList<>();
          if (before.rule() != rule) {
            changes.add(new Change(AuditedField.DELIVERY_RULE, before.rule().name(), rule.name()));
          }
          if (!Objects.equals(before.days(), after.days())) {
            changes.add(new Change(AuditedField.DELIVERY_DAYS, before.days(), after.days()));
          }
          events.publishEvent(
              AuditEntry.now(
                  clock,
                  Actor.admin(admin),
                  AuditedAction.DELIVERY_ZONE_CHANGED,
                  state.name(),
                  changes.toArray(Change[]::new)));
        });
  }
}
