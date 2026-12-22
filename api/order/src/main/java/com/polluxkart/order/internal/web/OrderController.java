package com.polluxkart.order.internal.web;

import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PlaceOrder;
import com.polluxkart.order.internal.PlacedOrder;
import com.polluxkart.order.internal.Placements;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Orders of a shopper who is signed in. Placing one needs an {@code Idempotency-Key}, a new UUID for each attempt
 * that the page makes, so that a double click or a lost answer places it once and gets the same answer.
 */
@RestController
class OrderController {

  private final Placements placements;

  OrderController(Placements placements) {
    this.placements = placements;
  }

  /**
   * Places the order of the shopper's cart, to one of their own addresses, at exactly the total that they saw. The
   * stock is held before the order is saved. Every repeat of the attempt answers with the same order.
   */
  @PostMapping("/api/v1/orders")
  @ResponseStatus(HttpStatus.CREATED)
  PlacedView placeOrder(
      @AuthenticationPrincipal UserId shopper,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody Asked asked) {
    return PlacedView.of(
        placements.place(
            shopper,
            idempotencyKey,
            new PlaceOrder(
                asked.addressId(),
                asked.paymentMethod(),
                new Money(asked.expectedTotalPaise()),
                asked.couponCode())));
  }

  /**
   * @param addressId one of the shopper's own saved addresses, as for the quote
   * @param paymentMethod as for the quote
   * @param expectedTotalPaise the total of the quote that the page showed. Another total is refused with {@code
   *     price_changed}
   * @param couponCode the code of the quote, as the shopper typed it. Null or empty for none
   */
  record Asked(
      @NotNull UUID addressId,
      @NotNull PaymentMethod paymentMethod,
      @NotNull @PositiveOrZero Long expectedTotalPaise,
      @Nullable @Size(max = 40) String couponCode) {}

  /**
   * @param number such as PK2612-00042, which the shopper and the shop call the order by
   * @param status PENDING_PAYMENT for an order paid online, CONFIRMED for cash on delivery
   * @param totalPaise what the shopper pays, GST included
   */
  record PlacedView(
      String number, OrderStatus status, PaymentMethod paymentMethod, long totalPaise, Instant placedAt) {

    static PlacedView of(PlacedOrder order) {
      return new PlacedView(
          order.number(), order.status(), order.paymentMethod(), order.total().paise(), order.placedAt());
    }
  }
}
