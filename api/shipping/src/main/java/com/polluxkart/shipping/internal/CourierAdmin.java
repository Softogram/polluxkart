package com.polluxkart.shipping.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.internal.persistence.Couriers;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The couriers that the shop books. Only admins change them, and nobody deletes one. */
@Service
public class CourierAdmin {

  private final Couriers couriers;
  private final ShippingProvider provider;
  private final ShippingLog log;

  CourierAdmin(Couriers couriers, ShippingProvider provider, ShippingLog log) {
    this.couriers = couriers;
    this.provider = provider;
    this.log = log;
  }

  /** The offered ones first, each part by name. */
  public List<Courier> all() {
    return couriers.all();
  }

  public Courier read(UUID id) {
    return couriers.find(id).orElseThrow(() -> noCourier(id));
  }

  /** The tracking page may be null, for a courier without one. */
  @Transactional
  public UUID add(UserId admin, String name, @Nullable String trackingPage) {
    String page = textOf(TrackingPage.of(trackingPage));
    UUID id = couriers.add(name, page).orElseThrow(CourierAdmin::nameTaken);
    var changes = new ArrayList<Change>();
    changes.add(new Change(AuditedField.COURIER_NAME, null, name));
    if (page != null) {
      changes.add(new Change(AuditedField.TRACKING_PAGE, null, page));
    }
    log.write(admin, AuditedAction.COURIER_ADDED, id, changes);
    return id;
  }

  /** Its status stays as it is. A change that changes nothing leaves no trace. */
  @Transactional
  public void change(
      UserId admin, UUID id, long version, String name, @Nullable String trackingPage) {
    String page = textOf(TrackingPage.of(trackingPage));
    Courier before = hold(id);
    if (version != before.version()) {
      throw new OptimisticLockingFailureException(
          "the form shows version " + version + ", and the newest is " + before.version());
    }
    var changes = new ArrayList<Change>();
    if (!before.name().equals(name)) {
      changes.add(new Change(AuditedField.COURIER_NAME, before.name(), name));
    }
    if (!Objects.equals(before.trackingPage(), page)) {
      changes.add(new Change(AuditedField.TRACKING_PAGE, before.trackingPage(), page));
    }
    if (changes.isEmpty()) {
      return;
    }
    if (!couriers.change(id, name, page)) {
      throw nameTaken();
    }
    log.write(admin, AuditedAction.COURIER_CHANGED, id, changes);
  }

  /**
   * Hides a courier or offers it again. It does not count up the version, so a form that another admin has
   * open still saves, and that form does not hold the status.
   */
  @Transactional
  public void changeStatus(UserId admin, UUID id, CourierStatus status) {
    Courier before = hold(id);
    if (before.status() == status) {
      return;
    }
    couriers.changeStatus(id, status);
    log.write(
        admin,
        status == CourierStatus.HIDDEN ? AuditedAction.COURIER_HIDDEN : AuditedAction.COURIER_OFFERED,
        id,
        List.of(new Change(AuditedField.COURIER_STATUS, before.status().name(), status.name())));
  }

  /** What a shopper would read for a parcel with this number. A hidden courier answers too. */
  public Tracking tracking(UUID id, String number) {
    TrackingNumber trackingNumber = TrackingNumber.of(number);
    return provider.tracking(read(id), trackingNumber);
  }

  private Courier hold(UUID id) {
    return couriers.findAndHold(id).orElseThrow(() -> noCourier(id));
  }

  private static @Nullable String textOf(@Nullable TrackingPage page) {
    return page == null ? null : page.text();
  }

  private static ServiceException nameTaken() {
    return new ServiceException(ShippingErrorCode.COURIER_EXISTS, "another courier has this name");
  }

  private static ServiceException noCourier(UUID id) {
    return new ServiceException(ShippingErrorCode.COURIER_NOT_FOUND, "there is no courier " + id);
  }
}
