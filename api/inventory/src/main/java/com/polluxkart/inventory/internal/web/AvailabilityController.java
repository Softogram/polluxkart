package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.internal.Availability;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whether each version of a product can be bought now, for everybody. The page of a product asks for all its
 * versions at once, and anew for each visit, so the answer is never kept anywhere ({@code no-store}, as every
 * answer that does not say otherwise).
 */
@RestController
class AvailabilityController {

  private final Availability availability;

  AvailabilityController(Availability availability) {
    this.availability = availability;
  }

  /** In stock or not, never a number. A version that nobody sells is out of stock, which is true. */
  @GetMapping("/api/v1/availability")
  Answer readAvailability(@Valid Request request) {
    return new Answer(
        availability.of(request.sku()).stream()
            .map(each -> new Version(each.sku(), each.inStock()))
            .toList());
  }

  /** @param sku the id of each version, at most 100 */
  record Request(@NotEmpty @Size(max = 100) List<@NotNull UUID> sku) {

    Request {
      sku = sku == null ? List.of() : sku;
    }
  }

  /** @param items one for each version asked for, once and in the order asked */
  record Answer(List<Version> items) {}

  /** @param inStock whether a shopper can buy at least one now */
  record Version(UUID sku, boolean inStock) {}
}
