package com.polluxkart.order.internal.web;

import com.polluxkart.order.internal.CashOnDelivery;
import com.polluxkart.order.internal.CashRule;
import com.polluxkart.order.internal.OrderErrorCode;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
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
 * The rule of cash on delivery for the whole shop: the highest total that may be paid in cash, how many open cash
 * orders one shopper may have, and the fee for cash. Where cash is offered at all is set area by area, with the
 * delivery areas.
 */
@RestController
@RequestMapping("/api/v1/admin/checkout/cash-on-delivery")
class CashOnDeliveryController {

  private final CashOnDelivery cash;

  CashOnDeliveryController(CashOnDelivery cash) {
    this.cash = cash;
  }

  @GetMapping
  View readCashOnDelivery() {
    CashRule.Saved saved = cash.rule();
    CashRule rule = saved.rule();
    return new View(rule.mostTotal().paise(), rule.openOrdersMost(), rule.fee().paise(), saved.version());
  }

  /**
   * @param version of the rule that the form showed. 409 when somebody changed it since
   */
  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCashOnDelivery(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @Valid @RequestBody Form form) {
    CashRule rule;
    try {
      rule = new CashRule(new Money(form.mostTotalPaise()), form.openOrdersMost(), new Money(form.feePaise()));
    } catch (CashRule.ReachesTheLaw tooHigh) {
      throw new ServiceException(OrderErrorCode.CASH_LIMITS_TOO_HIGH, tooHigh.getMessage(), tooHigh);
    }
    cash.change(admin, version, rule);
  }

  /**
   * @param mostTotalPaise the most that one order may cost when it is paid in cash, every fee included
   * @param openOrdersMost how many orders paid in cash one shopper may have on their way at once, the new one
   *     included
   * @param feePaise what paying in cash adds to an order, GST included. 0 for none
   * @param version to send back with a change
   */
  record View(long mostTotalPaise, int openOrdersMost, long feePaise, long version) {}

  /**
   * Together, the open orders at most times the highest total stay below 20000000 paise, which is Rs 2 lakh, or the
   * answer is 400 {@code cash_limits_too_high}.
   *
   * @param mostTotalPaise 100 to 19999999, which is Rs 1 to Rs 1,99,999.99
   * @param openOrdersMost 1 to 10
   * @param feePaise 0 to 100000, which is Rs 1,000
   */
  record Form(
      @NotNull @Min(CashRule.LEAST_MOST_TOTAL_PAISE) @Max(CashRule.MOST_MOST_TOTAL_PAISE) Long mostTotalPaise,
      @NotNull @Min(1) @Max(CashRule.MOST_OPEN_ORDERS) Integer openOrdersMost,
      @NotNull @Min(0) @Max(CashRule.MOST_FEE_PAISE) Long feePaise) {}
}
