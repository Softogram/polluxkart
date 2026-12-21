package com.polluxkart.shipping.internal.web;

import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.internal.Courier;
import com.polluxkart.shipping.internal.CourierAdmin;
import com.polluxkart.shipping.internal.CourierStatus;
import com.polluxkart.shipping.internal.Tracking;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins keep the couriers that the shop books. A change names the version that it begins with. There
 * is no delete: a courier is hidden instead.
 */
@RestController
@RequestMapping("/api/v1/admin/shipping/couriers")
class CourierAdminController {

  private final CourierAdmin couriers;

  CourierAdminController(CourierAdmin couriers) {
    this.couriers = couriers;
  }

  @GetMapping
  ListView readCouriers() {
    return new ListView(couriers.all().stream().map(View::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addCourier(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Form form) {
    return new Added(couriers.add(admin, form.name(), form.trackingPage()));
  }

  @GetMapping("/{id}")
  View readCourier(@PathVariable UUID id) {
    return View.of(couriers.read(id));
  }

  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCourier(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    couriers.change(admin, id, version, form.name(), form.trackingPage());
  }

  /** Hides a courier, or offers it again for new parcels. */
  @PutMapping("/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCourierStatus(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @Valid @RequestBody StatusForm form) {
    couriers.changeStatus(admin, id, form.status());
  }

  /** What a shopper would read for a parcel with this tracking number. It changes nothing. */
  @GetMapping("/{id}/tracking")
  TrackingView tryCourierTracking(@PathVariable UUID id, @RequestParam String number) {
    return TrackingView.of(couriers.tracking(id, number));
  }

  record ListView(List<View> items) {}

  record Added(UUID id) {}

  /** @param trackingPage with {number} where the tracking number goes, or null when it has none */
  record View(
      UUID id, long version, String name, @Nullable String trackingPage, CourierStatus status) {

    private static View of(Courier courier) {
      return new View(
          courier.id(), courier.version(), courier.name(), courier.trackingPage(), courier.status());
    }
  }

  /** @param trackingPage empty or null for a courier without one */
  record Form(
      @NotNull @Size(max = 60) String name, @Nullable @Size(max = 500) String trackingPage) {

    Form {
      name = Tidy.text(name);
      trackingPage = Tidy.text(trackingPage);
    }
  }

  record StatusForm(@NotNull CourierStatus status) {}

  /** @param link null when the courier has no tracking page */
  record TrackingView(String courier, String trackingNumber, @Nullable String link) {

    private static TrackingView of(Tracking tracking) {
      return new TrackingView(tracking.courier(), tracking.trackingNumber(), tracking.link());
    }
  }
}
