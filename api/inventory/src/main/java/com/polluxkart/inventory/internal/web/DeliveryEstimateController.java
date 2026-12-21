package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How long delivery to a pincode takes, for everybody. The page of a product asks it from the browser when a
 * shopper presses "Check", so the page itself stays the same for everybody. Never kept ({@code no-store}, as
 * every answer that does not say otherwise), so a change of a delivery area shows on the next question.
 */
@RestController
class DeliveryEstimateController {

  private final DeliveryAreas areas;

  DeliveryEstimateController(DeliveryAreas areas) {
    this.areas = areas;
  }

  /** "Not delivered" and "unknown" are answers, not errors. */
  @GetMapping("/api/v1/delivery-estimate")
  Answer readDeliveryEstimate(@Valid Request request) {
    DeliveryEstimate estimate = areas.deliveryEstimate(new Pincode(request.pincode()));
    return new Answer(
        request.pincode(),
        estimate.outcome(),
        estimate.district(),
        estimate.state(),
        estimate.fewestDays(),
        estimate.mostDays(),
        estimate.cashOnDelivery());
  }

  /** @param pincode six digits, and the first is not 0 */
  record Request(@NotNull @Pattern(regexp = Pincode.PATTERN) String pincode) {}

  /**
   * @param pincode as it was asked
   * @param district where it is, such as "Lucknow". Null when the shop does not know the pincode
   * @param state where it is. Null when the shop does not know the pincode
   * @param fewestDays from the order to the door. Only when the outcome is IN_DAYS
   * @param mostDays never fewer than fewestDays. Only when the outcome is IN_DAYS
   * @param cashOnDelivery whether the shopper may pay the courier in cash there. Only when the outcome is
   *     IN_DAYS
   */
  record Answer(
      String pincode,
      DeliveryOutcome outcome,
      @Nullable String district,
      @Nullable IndianState state,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      boolean cashOnDelivery) {}
}
