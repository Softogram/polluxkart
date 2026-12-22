package com.polluxkart.order.internal.web;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PlaceOrder;
import com.polluxkart.order.internal.PlacedOrder;
import com.polluxkart.order.internal.Placements;
import com.polluxkart.order.internal.ShopperOrders;
import com.polluxkart.order.internal.ShownOrder;
import com.polluxkart.order.internal.Supply;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
  private final ShopperOrders orders;

  OrderController(Placements placements, ShopperOrders orders) {
    this.placements = placements;
    this.orders = orders;
  }

  /**
   * One order of the shopper, as it was placed, and where it stands. Another shopper's order answers 404
   * {@code order_not_found}, exactly as a number that no order has.
   */
  @GetMapping("/api/v1/orders/{number}")
  ShownView readOwnOrder(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    return ShownView.of(orders.one(shopper, number));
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
   * Every amount is in paise, GST included, as the order saved it, and is never worked out again elsewhere.
   *
   * @param number such as PK2612-00042
   * @param status where the goods are: PENDING_PAYMENT while an order paid online waits for its payment, CONFIRMED
   *     once it is paid or when it is paid in cash
   * @param lines in the order of the cart
   * @param units how many things the lines hold together
   * @param goodsPaise the lines before any discount
   * @param discountPaise what a coupon took off. 0 for none
   * @param deliveryFeePaise 0 when delivery is free
   * @param cashFeePaise what paying in cash added. 0 for none, and for an order paid online
   * @param totalPaise what the shopper pays: the goods less the discount, the delivery fee and the fee for cash
   * @param supply whether the GST is CGST and SGST, or IGST
   * @param fewestDays from the order to the door, as the checkout promised
   * @param mostDays never fewer than fewestDays
   */
  record ShownView(
      String number,
      Instant placedAt,
      OrderStatus status,
      PaymentMethod paymentMethod,
      List<LineView> lines,
      int units,
      long goodsPaise,
      long discountPaise,
      long deliveryFeePaise,
      long cashFeePaise,
      long totalPaise,
      Supply supply,
      long cgstPaise,
      long sgstPaise,
      long igstPaise,
      DeliverToView deliverTo,
      int fewestDays,
      int mostDays) {

    static ShownView of(ShownOrder order) {
      var to = order.deliverTo();
      return new ShownView(
          order.number(),
          order.placedAt(),
          order.status(),
          order.paymentMethod(),
          order.lines().stream().map(LineView::of).toList(),
          order.units(),
          order.goods().paise(),
          order.discount().paise(),
          order.deliveryFee().paise(),
          order.cashFee().paise(),
          order.total().paise(),
          order.supply(),
          order.cgst().paise(),
          order.sgst().paise(),
          order.igst().paise(),
          new DeliverToView(
              to.name(),
              to.phone(),
              to.line1(),
              to.line2(),
              to.landmark(),
              to.city(),
              to.state(),
              to.pincode(),
              to.district()),
          order.fewestDays(),
          order.mostDays());
    }
  }

  /**
   * One line as it was sold. Its product may have changed or gone since.
   *
   * @param name of its product
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the one that the checkout showed. Null for none
   * @param unitPricePaise what one cost
   * @param amountPaise the price times the quantity
   */
  record LineView(
      String name,
      String brand,
      String choices,
      @Nullable PictureView picture,
      int quantity,
      long unitPricePaise,
      long amountPaise) {

    static LineView of(ShownOrder.Line line) {
      return new LineView(
          line.name(),
          line.brand(),
          line.choices(),
          PictureView.of(line.picture()),
          line.quantity(),
          line.unitPrice().paise(),
          line.amount().paise());
    }
  }

  /**
   * Where the parcel goes, as it was when the order was placed.
   *
   * @param name of whoever takes the parcel
   * @param phone ten digits
   * @param district where the directory puts the pincode, such as "Lucknow"
   */
  record DeliverToView(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      IndianState state,
      String pincode,
      String district) {}

  /**
   * @param files the same picture in several sizes, the smallest first
   * @param alt what is to be seen on it
   */
  record PictureView(List<PictureFileView> files, String alt) {

    static @Nullable PictureView of(@Nullable CatalogPicture picture) {
      return picture == null
          ? null
          : new PictureView(
              picture.files().stream()
                  .map(file -> new PictureFileView(file.address(), file.width(), file.height()))
                  .toList(),
              picture.alt());
    }
  }

  /**
   * @param address where a browser finds it. What is there never changes
   * @param width in pixels, as height
   */
  record PictureFileView(String address, int width, int height) {}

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
