package com.polluxkart.order.internal.web;

import com.polluxkart.order.internal.DeliveryFeeRule;
import com.polluxkart.order.internal.DeliveryFees;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;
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
 * The rule of the delivery fee for the whole shop: what an order pays for delivery, and from which value of goods it
 * is delivered free. Only the checkout quote applies it, from the next quote on.
 */
@RestController
@RequestMapping("/api/v1/admin/checkout/delivery-fee")
class DeliveryFeeController {

  private final DeliveryFees fees;

  DeliveryFeeController(DeliveryFees fees) {
    this.fees = fees;
  }

  @GetMapping
  View readDeliveryFee() {
    DeliveryFeeRule.Saved saved = fees.rule();
    Money freeFrom = saved.rule().freeFrom();
    return new View(saved.rule().fee().paise(), freeFrom == null ? null : freeFrom.paise(), saved.version());
  }

  /** @param version of the rule that the form showed. 409 when somebody changed it since */
  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeDeliveryFee(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @Valid @RequestBody Form form) {
    Long freeFrom = form.freeFromPaise();
    fees.change(
        admin,
        version,
        new DeliveryFeeRule(new Money(form.feePaise()), freeFrom == null ? null : new Money(freeFrom)));
  }

  /**
   * @param feePaise what an order pays for delivery, GST included. 0 when delivery is free for every order
   * @param freeFromPaise goods of this value or more, GST included and after any discount, are delivered free. Null
   *     when every order pays the fee
   * @param version to send back with a change
   */
  record View(long feePaise, @Nullable Long freeFromPaise, long version) {}

  /**
   * @param feePaise 0 to 1000000, which is Rs 10,000. 0 makes delivery free for every order
   * @param freeFromPaise 1 to 100000000, which is Rs 10 lakh, or null when every order pays the fee
   */
  record Form(
      @NotNull @Min(0) @Max(DeliveryFeeRule.MOST_FEE_PAISE) Long feePaise,
      @Nullable @Min(1) @Max(DeliveryFeeRule.MOST_FREE_FROM_PAISE) Long freeFromPaise) {}
}
