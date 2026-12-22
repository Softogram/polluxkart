package com.polluxkart.order.internal.web;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.order.internal.Charge;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.Quote;
import com.polluxkart.order.internal.Quotes;
import com.polluxkart.order.internal.Supply;
import com.polluxkart.order.internal.TaxedLine;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Checkout for a shopper who is signed in. The quote is a {@code POST} because it carries what the shopper chose,
 * and it changes nothing: sent twice, it answers twice the same, while nothing else changed. Nobody keeps its answer
 * ({@code no-store}, as every answer that does not say otherwise).
 */
@RestController
class CheckoutController {

  private final Quotes quotes;

  CheckoutController(Quotes quotes) {
    this.quotes = quotes;
  }

  /**
   * What the cart of the shopper costs, delivered to one of their own addresses, with every amount worked out here,
   * so the page does no sums. It answers also when the order cannot be placed as it stands, and says why.
   */
  @PostMapping("/api/v1/checkout/quote")
  QuoteView quoteCheckout(@AuthenticationPrincipal UserId shopper, @Valid @RequestBody Asked asked) {
    return QuoteView.of(quotes.quote(shopper, asked.addressId(), asked.paymentMethod(), asked.couponCode(), null));
  }

  /**
   * @param addressId one of the shopper's own saved addresses
   * @param paymentMethod how they mean to pay
   * @param couponCode the code that the shopper typed, in any letters. Null or empty for none
   */
  record Asked(
      @NotNull UUID addressId, @NotNull PaymentMethod paymentMethod, @Nullable @Size(max = 40) String couponCode) {}

  /**
   * Every amount is in paise, GST included, and is a sum of the lines and the delivery fee, never worked out again
   * elsewhere.
   *
   * @param lines in the order of the cart, the newest first
   * @param units how many things the lines on sale hold together
   * @param goodsPaise the lines on sale at today's prices, before any discount
   * @param discountPaise what the coupon takes off the goods. 0 without a coupon that applies
   * @param coupon the code that the shopper typed and whether it works. Null when they typed none
   * @param totalPaise what the shopper pays: the goods less the discount, the delivery fee, and the fee for cash when
   *     the shopper chose cash
   * @param taxablePaise the value of the goods and the fees without GST
   * @param cgstPaise the central half of the GST, inside the shop's own state. 0 to another state
   * @param sgstPaise the state half of the GST, inside the shop's own state. 0 to another state
   * @param igstPaise the GST to another state. 0 inside the shop's own state
   * @param placeOfSupply the state that the GST follows: the directory's state of the pincode, or the address's own
   *     when the directory does not know the pincode
   * @param supply whether the GST is CGST and SGST, or IGST
   * @param cash whether this order may be paid in cash to the courier, told also when online payment is chosen
   * @param problems what stops the order, in a fixed order. Empty when it can be placed
   */
  record QuoteView(
      List<LineView> lines,
      int units,
      long goodsPaise,
      long discountPaise,
      @Nullable CouponView coupon,
      DeliveryView delivery,
      long totalPaise,
      long taxablePaise,
      long cgstPaise,
      long sgstPaise,
      long igstPaise,
      IndianState placeOfSupply,
      Supply supply,
      PaymentMethod paymentMethod,
      CashView cash,
      List<Quote.Problem> problems) {

    static QuoteView of(Quote quote) {
      return new QuoteView(
          quote.lines().stream().map(LineView::of).toList(),
          quote.units(),
          quote.goods().paise(),
          quote.discount().paise(),
          CouponView.of(quote.coupon()),
          DeliveryView.of(quote.delivery(), quote.deliveryFee(), quote.freeDeliveryFrom()),
          quote.total().paise(),
          quote.taxable().paise(),
          quote.cgst().paise(),
          quote.sgst().paise(),
          quote.igst().paise(),
          quote.placeOfSupply(),
          quote.supply(),
          quote.paymentMethod(),
          CashView.of(quote.cash()),
          quote.problems());
    }
  }

  /**
   * A code that the shopper typed.
   *
   * @param code as the shop keeps it, in capitals and without spaces
   * @param outcome APPLIES when it takes something off this order, or why it does not
   * @param minimumOrderPaise what the goods must come to, only when the outcome is BELOW_MINIMUM
   */
  record CouponView(String code, CouponOutcome outcome, @Nullable Long minimumOrderPaise) {

    static @Nullable CouponView of(Quote.@Nullable Coupon coupon) {
      if (coupon == null) {
        return null;
      }
      Money minimum = coupon.minimumOrder();
      return new CouponView(coupon.code(), coupon.outcome(), minimum == null ? null : minimum.paise());
    }
  }

  /**
   * Cash on delivery for this order. When the shopper chose cash, each refusal is also among the problems, and the
   * total holds the fee.
   *
   * @param refusals each rule of cash that does not hold, in the order of the problems: {@code CASH_NOT_OFFERED}
   *     alone where the area does not offer cash, else {@code CASH_ABOVE_LIMIT}, {@code CASH_ORDERS_AT_LIMIT} or both.
   *     Empty when the order may be paid in cash
   * @param feePaise what paying in cash adds to this order, GST included. 0 for none
   * @param mostTotalPaise the most that one order may cost in cash, every fee included
   * @param openOrdersMost how many orders paid in cash one shopper may have on their way at once
   * @param openOrders how many orders paid in cash this shopper has on their way now. Above the most only after an
   *     admin lowered it
   */
  record CashView(
      List<Quote.Problem> refusals, long feePaise, long mostTotalPaise, int openOrdersMost, int openOrders) {

    static CashView of(Quote.Cash cash) {
      return new CashView(
          cash.refusals(),
          cash.fee().paise(),
          cash.mostTotal().paise(),
          cash.openOrdersMost(),
          cash.openOrders());
    }
  }

  /**
   * One line of the cart. A line that is not on sale has no amounts, and counts in no sum.
   *
   * @param sku the id of the version
   * @param slug the last part of the address of its product
   * @param name of its product
   * @param choices what makes it different from the other versions, such as "Black, 128 GB". Empty for a product
   *     with one version
   * @param options the same choices by the key of their field, as the address of the version's page names them
   * @param stock whether it can be ordered as it is, without saying how many units there are
   * @param unitPricePaise the price of one, today
   * @param amountPaise the price times the quantity
   * @param discountPaise this line's share of a discount
   * @param taxablePaise its value without GST
   * @param gstRateBps its GST rate in hundredths of a percent, so 1800 is 18%
   * @param hsnCode the number that GST has for its kind of product
   */
  record LineView(
      UUID sku,
      String slug,
      String name,
      String brand,
      String choices,
      Map<String, String> options,
      @Nullable PictureView picture,
      int quantity,
      Quote.Stock stock,
      @Nullable Long unitPricePaise,
      @Nullable Long mrpPaise,
      @Nullable Long amountPaise,
      @Nullable Long discountPaise,
      @Nullable Long taxablePaise,
      @Nullable Integer gstRateBps,
      @Nullable String hsnCode,
      @Nullable Long cgstPaise,
      @Nullable Long sgstPaise,
      @Nullable Long igstPaise) {

    static LineView of(Quote.Line line) {
      CatalogVersion version = line.version();
      TaxedLine taxed = line.taxed();
      boolean priced = taxed != null;
      return new LineView(
          version.sku().value(),
          version.slug(),
          version.name(),
          version.brand(),
          version.choices(),
          version.options(),
          PictureView.of(version.picture()),
          line.quantity(),
          line.stock(),
          priced ? version.price().paise() : null,
          priced ? version.mrp().paise() : null,
          priced ? taxed.amount().paise() : null,
          priced ? taxed.discount().paise() : null,
          priced ? taxed.taxable().paise() : null,
          priced ? taxed.rate().basisPoints() : null,
          priced ? version.hsnCode() : null,
          priced ? taxed.cgst().paise() : null,
          priced ? taxed.sgst().paise() : null,
          priced ? taxed.igst().paise() : null);
    }
  }

  /**
   * Delivery to the address: its fee with the GST inside it, and what the shop promises there.
   *
   * @param feePaise GST included, as the rule of the delivery fee gives it for these goods. 0 when it is free
   * @param taxablePaise the fee without GST
   * @param freeFromPaise goods of this value or more are delivered free. Null when there is no such value, and when
   *     delivery is free for every order
   * @param district where the pincode is, such as "Lucknow". Null only for a pincode that the directory does not
   *     know
   * @param state where the directory puts the pincode. Null only for a pincode that it does not know
   * @param fewestDays from the order to the door, only when the outcome is {@code IN_DAYS}
   * @param mostDays never fewer than fewestDays
   */
  record DeliveryView(
      long feePaise,
      long taxablePaise,
      long cgstPaise,
      long sgstPaise,
      long igstPaise,
      @Nullable Long freeFromPaise,
      DeliveryOutcome outcome,
      @Nullable String district,
      @Nullable IndianState state,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays) {

    static DeliveryView of(DeliveryEstimate estimate, Charge fee, @Nullable Money freeFrom) {
      return new DeliveryView(
          fee.amount().paise(),
          fee.taxable().paise(),
          fee.cgst().paise(),
          fee.sgst().paise(),
          fee.igst().paise(),
          freeFrom == null ? null : freeFrom.paise(),
          estimate.outcome(),
          estimate.district(),
          estimate.state(),
          estimate.fewestDays(),
          estimate.mostDays());
    }
  }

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

  /** @param width in pixels, as {@code height} */
  record PictureFileView(String address, int width, int height) {}
}
