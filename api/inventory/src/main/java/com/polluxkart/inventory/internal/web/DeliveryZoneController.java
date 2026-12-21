package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.inventory.internal.ZoneRule;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The zones of the shop, one for each state and union territory: whether the shop delivers there, and in how
 * many days. Every zone begins as "not decided", and shoppers there read that the shop cannot say yet.
 */
@RestController
@RequestMapping("/api/v1/admin/inventory/delivery-zones")
class DeliveryZoneController {

  private final DeliveryAreas areas;

  DeliveryZoneController(DeliveryAreas areas) {
    this.areas = areas;
  }

  /** All 36, in the order of their names in the API. */
  @GetMapping
  Overview readDeliveryZones() {
    return new Overview(
        areas.zones().stream()
            .map(
                zone ->
                    new View(
                        zone.state(),
                        zone.rule(),
                        zone.fewestDays(),
                        zone.mostDays(),
                        zone.pincodes(),
                        zone.version()))
            .toList());
  }

  /** @param version of the zone that the form showed. 409 when somebody changed it since */
  @PutMapping("/{state}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeDeliveryZone(
      @AuthenticationPrincipal UserId admin,
      @PathVariable IndianState state,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    areas.changeZone(admin, state, version, form.rule(), form.fewestDays(), form.mostDays());
  }

  /** @param items all 36 */
  record Overview(List<View> items) {}

  /**
   * @param fewestDays from the order to the door. Only when the rule is IN_DAYS
   * @param mostDays never fewer than fewestDays. Only when the rule is IN_DAYS
   * @param pincodes how many pincodes of the directory are in this zone
   * @param version to send back with a change
   */
  record View(
      IndianState state,
      ZoneRule rule,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      int pincodes,
      long version) {}

  /**
   * Days that do not fit the rule are refused with {@code days_do_not_fit}.
   *
   * @param fewestDays 1 to 30, with IN_DAYS only
   * @param mostDays fewestDays to 30, with IN_DAYS only
   */
  record Form(@NotNull ZoneRule rule, @Nullable Integer fewestDays, @Nullable Integer mostDays) {}
}
