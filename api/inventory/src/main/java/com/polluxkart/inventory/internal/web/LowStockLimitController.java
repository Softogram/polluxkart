package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.internal.LowStockLimit;
import com.polluxkart.inventory.internal.StockAdmin;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * What "low" means for the stock of the whole shop: a version runs low when what shoppers can still buy is
 * this many or fewer. The page of low stock shows those versions.
 */
@RestController
@RequestMapping("/api/v1/admin/inventory/low-stock-limit")
class LowStockLimitController {

  private final StockAdmin stock;

  LowStockLimitController(StockAdmin stock) {
    this.stock = stock;
  }

  @GetMapping
  View readLowStockLimit() {
    LowStockLimit limit = stock.lowStockLimit();
    return new View(limit.units(), limit.version());
  }

  /** @param version of the limit that the form showed. 409 when somebody changed it since */
  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeLowStockLimit(
      @AuthenticationPrincipal UserId admin,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    stock.changeLowStockLimit(admin, version, form.units());
  }

  /**
   * @param units a version runs low when this many or fewer can still be sold
   * @param version to send back with a change
   */
  record View(int units, long version) {}

  /** @param units 0 to 1000. With 0, only versions with nothing left to sell run low */
  record Form(@NotNull @Min(0) @Max(LowStockLimit.MOST) Integer units) {}
}
