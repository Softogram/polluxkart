package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.cart.api.CartLine;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * What an order keeps of the quote that it was placed from: everything, and nothing worked out anew. The amounts are
 * #131's worked example, two phones at Rs 29,999 and 18% and a cover at Rs 29,999 and 5%, known to the paisa.
 */
class NewOrderTest {

  private static final CatalogPicture BOX =
      new CatalogPicture(
          List.of(new CatalogPicture.File("https://pictures.example/a56-800.webp", 800, 800)), "Galaxy A56, the box");
  private static final CatalogVersion PHONE = version("Galaxy A56", "Black", 29_999_00, 34_999_00, 1800, BOX);
  private static final CatalogVersion COVER = version("Clear Case", "", 29_999_00, 29_999_00, 500, null);
  private static final DeliveryFeeRule FEE = new DeliveryFeeRule(new Money(49_00), null);
  private static final CashRule CASH = new CashRule(new Money(50_000_00), 2, new Money(29_00));
  private static final OrderId ORDER = new OrderId(UUID.fromString("0190a1b2-0000-7000-8000-0000000000a1"));
  private static final UserId PRIYA = new UserId(UUID.fromString("0190a1b2-0000-7000-8000-0000000000b2"));
  private static final ReservationId HELD = new ReservationId(UUID.fromString("0190a1b2-0000-7000-8000-0000000000c3"));
  private static final Instant NOW = Instant.parse("2026-12-22T09:30:00Z");

  @Test
  void insideTheShopsStateEveryLineAndSumIsTheQuotes() {
    Quote quote = quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.ONLINE, line(PHONE, 2), line(COVER, 1));

    NewOrder order = NewOrder.of(ORDER, PRIYA, quote, HELD, NOW);

    assertThat(order.lines()).hasSize(2);
    NewOrder.Line phone = order.lines().get(0);
    assertThat(phone.position()).isEqualTo(1);
    assertThat(phone.sku()).isEqualTo(PHONE.sku());
    assertThat(List.of(phone.slug(), phone.name(), phone.brand(), phone.choices(), phone.hsnCode()))
        .containsExactly("galaxy-a56", "Galaxy A56", "Samsung", "Black", "8517");
    assertThat(phone.picture()).isEqualTo(BOX);
    assertThat(phone.rate()).isEqualTo(new GstRate(1800));
    assertThat(List.of(phone.mrp().paise(), phone.unitPrice().paise())).containsExactly(34_999_00L, 29_999_00L);
    assertThat(phone.quantity()).isEqualTo(2);
    assertThat(parts(phone.taxed())).containsExactly(5_999_800L, 0L, 5_084_576L, 457_612L, 457_612L, 0L);
    NewOrder.Line cover = order.lines().get(1);
    assertThat(cover.position()).isEqualTo(2);
    assertThat(cover.picture()).isNull();
    assertThat(cover.choices()).isEmpty();
    assertThat(cover.rate()).isEqualTo(new GstRate(500));
    assertThat(parts(cover.taxed())).containsExactly(2_999_900L, 0L, 2_857_048L, 71_426L, 71_426L, 0L);

    assertThat(order.units()).isEqualTo(3);
    assertThat(order.deliveryFee()).isEqualTo(quote.deliveryFee());
    assertThat(order.deliveryFee().amount()).isEqualTo(new Money(49_00));
    assertThat(sums(order)).containsExactly(8_999_700L, 0L, 9_004_600L, quote.taxable().paise(), quote.cgst().paise(), quote.sgst().paise(), 0L);
    assertThat(order.total()).isEqualTo(quote.total());
    assertThat(order.taxable().plus(order.cgst()).plus(order.sgst()).plus(order.igst())).isEqualTo(order.total());
    assertThat(order.supply()).isEqualTo(Supply.WITHIN_STATE);
    assertThat(order.placeOfSupply()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(order.shop()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(order.address()).isEqualTo(quote.address());
    assertThat(List.of(order.district(), order.fewestDays(), order.mostDays())).containsExactly("Lucknow", 2, 4);
    assertThat(order.id()).isEqualTo(ORDER);
    assertThat(order.shopper()).isEqualTo(PRIYA);
    assertThat(order.reservation()).isEqualTo(HELD);
    assertThat(order.placedAt()).isEqualTo(NOW);
    assertThat(order.skus()).containsExactly(PHONE.sku(), COVER.sku());
  }

  @Test
  void toAnotherStateEveryLineAndTheFeeCarryIgstOnly() {
    Quote quote =
        quote(IndianState.KARNATAKA, "Bengaluru", PaymentMethod.ONLINE, line(PHONE, 2), line(COVER, 1));

    NewOrder order = NewOrder.of(ORDER, PRIYA, quote, HELD, NOW);

    assertThat(order.supply()).isEqualTo(Supply.BETWEEN_STATES);
    assertThat(order.placeOfSupply()).isEqualTo(IndianState.KARNATAKA);
    assertThat(order.lines())
        .allSatisfy(
            line -> {
              assertThat(line.taxed().cgst()).isEqualTo(Money.ZERO);
              assertThat(line.taxed().sgst()).isEqualTo(Money.ZERO);
              assertThat(line.taxed().igst().paise()).isPositive();
            });
    assertThat(order.deliveryFee().cgst()).isEqualTo(Money.ZERO);
    assertThat(order.deliveryFee().igst().paise()).isPositive();
    assertThat(List.of(order.cgst(), order.sgst())).containsOnly(Money.ZERO);
    assertThat(order.igst()).isEqualTo(quote.igst());
    assertThat(order.total()).isEqualTo(quote.total());
  }

  /**
   * An order keeps the state that its quote was taxed with. The tax settings may change between the two (#154), and an
   * order must never say one state and carry the GST of another.
   */
  @Test
  void theShopsStateIsTheOneThatTheQuoteWasTaxedWith() {
    DeliveryAddress lucknow =
        new DeliveryAddress(
            "Priya Sharma",
            "9876543210",
            "12 Lotus Apartments",
            null,
            null,
            "Lucknow",
            IndianState.UTTAR_PRADESH,
            "226001");
    Quote quote =
        Pricing.quote(
            lucknow,
            List.of(line(PHONE, 1)),
            List.of(PHONE),
            List.of(new Available(PHONE.sku(), 50)),
            new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4, true),
            PaymentMethod.ONLINE,
            FEE,
            CASH,
            0,
            IndianState.KARNATAKA,
            null);

    NewOrder order = NewOrder.of(ORDER, PRIYA, quote, HELD, NOW);

    assertThat(quote.shop()).isEqualTo(IndianState.KARNATAKA);
    assertThat(order.shop()).isEqualTo(IndianState.KARNATAKA);
    assertThat(order.placeOfSupply()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(order.supply()).isEqualTo(Supply.BETWEEN_STATES);
    assertThat(order.igst().paise()).isPositive();
  }

  /** The fee for cash goes into the order as the quote charged it, beside the delivery fee (#134). */
  @Test
  void aCashOrderKeepsItsFeeForCashAndAnOnlineOrderHasNone() {
    Quote inCash = quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.CASH_ON_DELIVERY, line(PHONE, 1));
    Quote online = quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.ONLINE, line(PHONE, 1));

    NewOrder cash = NewOrder.of(ORDER, PRIYA, inCash, HELD, NOW);
    NewOrder paid = NewOrder.of(ORDER, PRIYA, online, HELD, NOW);

    assertThat(cash.cashFee()).isEqualTo(inCash.cashFee());
    assertThat(cash.cashFee().amount()).isEqualTo(new Money(29_00));
    assertThat(cash.total()).isEqualTo(new Money(29_999_00 + 49_00 + 29_00)).isEqualTo(inCash.total());
    assertThat(sums(cash))
        .containsExactly(
            29_999_00L,
            0L,
            30_077_00L,
            inCash.taxable().paise(),
            inCash.cgst().paise(),
            inCash.sgst().paise(),
            0L);
    assertThat(cash.taxable().plus(cash.cgst()).plus(cash.sgst()).plus(cash.igst())).isEqualTo(cash.total());
    assertThat(paid.cashFee()).isEqualTo(Charge.NONE);
    assertThat(paid.total()).isEqualTo(new Money(29_999_00 + 49_00));
  }

  @Test
  void onlineWaitsForItsPaymentAndCashIsConfirmed() {
    NewOrder online =
        NewOrder.of(
            ORDER,
            PRIYA,
            quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.ONLINE, line(PHONE, 1)),
            HELD,
            NOW);
    NewOrder cash =
        NewOrder.of(
            ORDER,
            PRIYA,
            quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.CASH_ON_DELIVERY, line(PHONE, 1)),
            HELD,
            NOW);

    assertThat(List.of(online.status(), online.paymentStatus()))
        .containsExactly(OrderStatus.PENDING_PAYMENT, PaymentStatus.AWAITING);
    assertThat(List.of(cash.status(), cash.paymentStatus()))
        .containsExactly(OrderStatus.CONFIRMED, PaymentStatus.COD_PENDING);
    assertThat(cash.paymentMethod()).isEqualTo(PaymentMethod.CASH_ON_DELIVERY);
  }

  @Test
  void aQuoteThatCannotBePlacedMakesNoOrder() {
    CatalogVersion gone = new CatalogVersion(
        new SkuId(UUID.randomUUID()), false, "galaxy-s20", "Galaxy S20", "Samsung", "", Map.of(),
        new Money(20_000_00), new Money(20_000_00), 0, null, null, null);
    Quote withAGoneLine =
        quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.ONLINE, List.of(PHONE, gone), line(PHONE, 1), line(gone, 1));
    Quote empty = quote(IndianState.UTTAR_PRADESH, "Lucknow", PaymentMethod.ONLINE);

    assertThat(withAGoneLine.canBePlaced()).isFalse();
    assertThatThrownBy(() -> NewOrder.of(ORDER, PRIYA, withAGoneLine, HELD, NOW))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cannot be placed");
    assertThatThrownBy(() -> NewOrder.of(ORDER, PRIYA, empty, HELD, NOW))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // Helpers.

  private static List<Long> parts(TaxedLine taxed) {
    return List.of(
        taxed.amount().paise(),
        taxed.discount().paise(),
        taxed.taxable().paise(),
        taxed.cgst().paise(),
        taxed.sgst().paise(),
        taxed.igst().paise());
  }

  /** goods, discount, total, taxable, CGST, SGST and IGST, in paise. */
  private static List<Long> sums(NewOrder order) {
    return List.of(
        order.goods().paise(),
        order.discount().paise(),
        order.total().paise(),
        order.taxable().paise(),
        order.cgst().paise(),
        order.sgst().paise(),
        order.igst().paise());
  }

  private static Quote quote(IndianState state, String district, PaymentMethod pay, CartLine... cart) {
    return quote(state, district, pay, List.of(PHONE, COVER), cart);
  }

  private static Quote quote(
      IndianState state, String district, PaymentMethod pay, List<CatalogVersion> known, CartLine... cart) {
    return Pricing.quote(
        new DeliveryAddress(
            "Priya Sharma", "9876543210", "12 Lotus Apartments", "Hazratganj", null, district, state, "226001"),
        List.of(cart),
        known,
        known.stream().filter(CatalogVersion::onSale).map(version -> new Available(version.sku(), 50)).toList(),
        new DeliveryEstimate(DeliveryOutcome.IN_DAYS, district, state, 2, 4, true),
        pay,
        FEE,
        CASH,
        0,
        IndianState.UTTAR_PRADESH,
        null);
  }

  private static CartLine line(CatalogVersion version, int quantity) {
    return new CartLine(version.sku(), quantity);
  }

  private static CatalogVersion version(
      String name, String choices, long price, long mrp, int rate, CatalogPicture picture) {
    return new CatalogVersion(
        new SkuId(UUID.randomUUID()),
        true,
        name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'),
        name,
        "Samsung",
        choices,
        Map.of(),
        new Money(price),
        new Money(mrp),
        0,
        picture,
        rate == 500 ? "392690" : "8517",
        rate);
  }
}
