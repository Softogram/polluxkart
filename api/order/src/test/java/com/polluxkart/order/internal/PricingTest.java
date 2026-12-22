package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.cart.api.CartLine;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.order.internal.Quote.Problem;
import com.polluxkart.order.internal.Quote.Stock;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * How a quote is built from what the other services answered: the GST of each line from the engine, the state that
 * the GST follows, and what stops an order. The amounts are the worked examples A and B of
 * docs/design/high-level/data-model.md, so every one of them is known to the paisa.
 */
class PricingTest {

  /** Example A: Rs 59,000 at 18%, and two of it make Rs 1,18,000. */
  private static final CatalogVersion PHONE = version("Galaxy S25", 59_000_00, 1800, true);

  /** Example B: Rs 999 at 18%. */
  private static final CatalogVersion CASE = version("Clear Case", 999_00, 1800, true);

  private static final CatalogVersion GONE = version("Galaxy S20", 20_000_00, 1800, false);

  private static final DeliveryAddress LUCKNOW = address(IndianState.UTTAR_PRADESH);

  private static final DeliveryEstimate IN_TWO_TO_FOUR_DAYS =
      new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4, false);

  @Test
  void insideTheShopsStateEachLineHasCgstAndSgstFromTheEngine() {
    Quote quote = quote(List.of(line(PHONE, 2), line(CASE, 1)), IN_TWO_TO_FOUR_DAYS);

    assertThat(quote.supply()).isEqualTo(Supply.WITHIN_STATE);
    assertThat(quote.placeOfSupply()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(quote.lines()).extracting(Quote.Line::stock).containsExactly(Stock.IN_STOCK, Stock.IN_STOCK);
    assertThat(quote.lines().get(0).taxed())
        .isEqualTo(taxed(11_800_000, 1800, 10_000_000, 900_000, 900_000, 0));
    assertThat(quote.lines().get(1).taxed()).isEqualTo(taxed(99_900, 1800, 84_661, 7_620, 7_619, 0));
    assertThat(quote.units()).isEqualTo(3);
    assertThat(sums(quote))
        .containsExactly(11_899_900L, 0L, 11_899_900L, 10_084_661L, 907_620L, 907_619L, 0L, 1_815_239L);
    assertThat(quote.deliveryFee()).isEqualTo(Charge.NONE);
    assertThat(quote.problems()).isEmpty();
    assertThat(quote.canBePlaced()).isTrue();
  }

  @Test
  void toAnotherStateTheWholeGstIsIgst() {
    var bengaluru =
        new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Bengaluru", IndianState.KARNATAKA, 4, 6, false);

    Quote quote =
        Pricing.quote(
            address(IndianState.KARNATAKA),
            List.of(line(PHONE, 2), line(CASE, 1)),
            List.of(PHONE, CASE),
            plenty(PHONE, CASE),
            bengaluru,
            PaymentMethod.ONLINE,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.supply()).isEqualTo(Supply.BETWEEN_STATES);
    assertThat(quote.placeOfSupply()).isEqualTo(IndianState.KARNATAKA);
    assertThat(sums(quote))
        .containsExactly(11_899_900L, 0L, 11_899_900L, 10_084_661L, 0L, 0L, 1_815_239L, 1_815_239L);
    assertThat(quote.problems()).isEmpty();
  }

  /** The tax follows where the parcel goes, which the directory knows better than what somebody typed. */
  @Test
  void thePincodesStateDecidesTheGstAndAnAddressInAnotherStateMustBeCorrected() {
    Quote quote =
        Pricing.quote(
            address(IndianState.MAHARASHTRA),
            List.of(line(CASE, 1)),
            List.of(CASE),
            plenty(CASE),
            IN_TWO_TO_FOUR_DAYS,
            PaymentMethod.ONLINE,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.placeOfSupply()).isEqualTo(IndianState.UTTAR_PRADESH);
    assertThat(quote.supply()).isEqualTo(Supply.WITHIN_STATE);
    assertThat(quote.problems()).containsExactly(Problem.STATE_DOES_NOT_FIT);
    assertThat(quote.canBePlaced()).isFalse();
  }

  @Test
  void aPincodeThatTheDirectoryDoesNotKnowTakesTheAddresssStateAndStopsTheOrder() {
    Quote quote =
        Pricing.quote(
            address(IndianState.KARNATAKA),
            List.of(line(CASE, 1)),
            List.of(CASE),
            plenty(CASE),
            DeliveryEstimate.unknown(),
            PaymentMethod.ONLINE,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.placeOfSupply()).isEqualTo(IndianState.KARNATAKA);
    assertThat(quote.supply()).isEqualTo(Supply.BETWEEN_STATES);
    assertThat(quote.problems()).containsExactly(Problem.UNKNOWN_PINCODE);
  }

  @ParameterizedTest
  @CsvSource({"NOT_DELIVERED", "NOT_DECIDED"})
  void anAreaWithoutDaysStopsTheOrder(DeliveryOutcome outcome) {
    var there = new DeliveryEstimate(outcome, "Lucknow", IndianState.UTTAR_PRADESH, null, null, false);

    assertThat(quote(List.of(line(CASE, 1)), there).problems()).containsExactly(Problem.NOT_DELIVERED);
  }

  @ParameterizedTest
  @CsvSource({
    "ONLINE,           false, false, ''",
    "ONLINE,           true,  true,  ''",
    "CASH_ON_DELIVERY, true,  true,  ''",
    "CASH_ON_DELIVERY, false, false, CASH_NOT_OFFERED",
  })
  void cashOnDeliveryOnlyWhereTheAreaOffersIt(
      PaymentMethod method, boolean offered, boolean cash, String problem) {
    var there =
        new DeliveryEstimate(DeliveryOutcome.IN_DAYS, "Lucknow", IndianState.UTTAR_PRADESH, 2, 4, offered);

    Quote quote =
        Pricing.quote(
            LUCKNOW,
            List.of(line(CASE, 1)),
            List.of(CASE),
            plenty(CASE),
            there,
            method,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.cashOnDelivery()).isEqualTo(cash);
    assertThat(quote.paymentMethod()).isEqualTo(method);
    assertThat(quote.problems())
        .containsExactlyElementsOf(problem.isEmpty() ? List.of() : List.of(Problem.valueOf(problem)));
  }

  /**
   * A line that is not on sale has no price and counts in no sum. Lines that are out of stock or short of stock keep
   * their price, as in the cart, and stop the order until the shopper changes them.
   */
  @Test
  void linesThatCannotBeOrderedAsTheyAreStayInTheirPlaceAndStopTheOrder() {
    CatalogVersion charger = version("Charger", 1_499_00, 1800, true);

    Quote quote =
        Pricing.quote(
            LUCKNOW,
            List.of(line(PHONE, 2), line(GONE, 1), line(CASE, 3), line(charger, 1)),
            List.of(PHONE, GONE, CASE, charger),
            List.of(
                new Available(PHONE.sku(), 1), new Available(CASE.sku(), 3), new Available(charger.sku(), 0)),
            IN_TWO_TO_FOUR_DAYS,
            PaymentMethod.ONLINE,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.lines())
        .extracting(Quote.Line::stock)
        .containsExactly(Stock.SHORT_OF_STOCK, Stock.NOT_ON_SALE, Stock.IN_STOCK, Stock.OUT_OF_STOCK);
    assertThat(quote.lines().get(1).taxed()).isNull();
    assertThat(quote.lines().get(0).taxed().amount()).isEqualTo(new Money(11_800_000));
    assertThat(quote.lines().get(2).taxed().amount()).as("its own line, after one without a price")
        .isEqualTo(new Money(299_700));
    assertThat(quote.lines().get(3).taxed().amount()).isEqualTo(new Money(149_900));
    assertThat(quote.units()).isEqualTo(6);
    assertThat(quote.goods()).isEqualTo(new Money(11_800_000 + 299_700 + 149_900));
    assertThat(quote.problems()).containsExactly(Problem.LINES_TO_CHANGE);
  }

  @Test
  void aVersionThatInventoryDoesNotNameHasNoneToSell() {
    Quote quote =
        Pricing.quote(
            LUCKNOW,
            List.of(line(CASE, 1)),
            List.of(CASE),
            List.of(),
            IN_TWO_TO_FOUR_DAYS,
            PaymentMethod.ONLINE,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.lines()).extracting(Quote.Line::stock).containsExactly(Stock.OUT_OF_STOCK);
  }

  /** Only a version that was never on sale can be deleted, and no cart takes one. The cart leaves it out too. */
  @Test
  void aVersionThatCatalogDoesNotKnowIsLeftOut() {
    CatalogVersion unknown = version("Nothing", 1_00, 1800, true);

    Quote quote = quote(List.of(line(unknown, 1), line(CASE, 1)), IN_TWO_TO_FOUR_DAYS);

    assertThat(quote.lines()).extracting(line -> line.version().sku()).containsExactly(CASE.sku());
  }

  @Test
  void anEmptyCartCostsNothingAndCannotBeOrdered() {
    Quote quote = quote(List.of(), IN_TWO_TO_FOUR_DAYS);

    assertThat(quote.lines()).isEmpty();
    assertThat(sums(quote)).containsOnly(0L);
    assertThat(quote.units()).isZero();
    assertThat(quote.problems()).containsExactly(Problem.EMPTY_CART);
  }

  @Test
  void everyProblemAtOnceComesInTheOrderOfTheList() {
    Quote quote =
        Pricing.quote(
            address(IndianState.KARNATAKA),
            List.of(),
            List.of(),
            List.of(),
            DeliveryEstimate.unknown(),
            PaymentMethod.CASH_ON_DELIVERY,
            DeliveryFeeRule.FREE,
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.problems())
        .containsExactly(Problem.EMPTY_CART, Problem.UNKNOWN_PINCODE, Problem.CASH_NOT_OFFERED);
    var lucknow =
        new DeliveryEstimate(DeliveryOutcome.NOT_DELIVERED, "Lucknow", IndianState.UTTAR_PRADESH, null, null, false);
    assertThat(
            Pricing.quote(
                    address(IndianState.KARNATAKA),
                    List.of(line(GONE, 1)),
                    List.of(GONE),
                    List.of(),
                    lucknow,
                    PaymentMethod.CASH_ON_DELIVERY,
                    DeliveryFeeRule.FREE,
                    IndianState.UTTAR_PRADESH,
                    null)
                .problems())
        .containsExactly(
            Problem.LINES_TO_CHANGE, Problem.STATE_DOES_NOT_FIT, Problem.NOT_DELIVERED, Problem.CASH_NOT_OFFERED);
  }

  /**
   * Rs 49 below one paisa more than the goods: the fee's GST is in every sum of the quote, so the total is goods and
   * fee to the paisa.
   */
  @Test
  void aDeliveryFeeIsInTheTotalAndItsGstInTheSums() {
    Quote quote = quote(List.of(line(PHONE, 2), line(CASE, 1)), IN_TWO_TO_FOUR_DAYS, rule(4_900, 11_899_901L));

    Charge fee = quote.deliveryFee();
    assertThat(fee.amount()).isEqualTo(new Money(4_900));
    assertThat(fee).isEqualTo(Charge.of(new Money(4_900), priced(PHONE, 2, CASE, 1), Supply.WITHIN_STATE));
    assertThat(quote.total()).isEqualTo(new Money(11_904_800));
    assertThat(fee.taxable().plus(fee.tax())).isEqualTo(new Money(4_900));
    assertThat(quote.total()).isEqualTo(new Money(11_899_900 + 4_900));
    assertThat(quote.taxable()).isEqualTo(new Money(10_084_661).plus(fee.taxable()));
    assertThat(quote.cgst()).isEqualTo(new Money(907_620).plus(fee.cgst()));
    assertThat(quote.sgst()).isEqualTo(new Money(907_619).plus(fee.sgst()));
    assertThat(quote.taxable().plus(quote.tax())).isEqualTo(quote.total());
    assertThat(quote.freeDeliveryFrom()).isEqualTo(new Money(11_899_901));
  }

  /** Goods of exactly the value, or of one paisa more, are delivered free. */
  @ParameterizedTest
  @CsvSource({"11899900", "11899899"})
  void goodsOfTheValueOrMoreAreDeliveredFree(long freeFrom) {
    Quote quote = quote(List.of(line(PHONE, 2), line(CASE, 1)), IN_TWO_TO_FOUR_DAYS, rule(4_900, freeFrom));

    assertThat(quote.deliveryFee()).isEqualTo(Charge.NONE);
    assertThat(quote.total()).isEqualTo(new Money(11_899_900));
    assertThat(quote.freeDeliveryFrom()).as("the shopper reads why it is free").isEqualTo(new Money(freeFrom));
  }

  /** Nothing on sale, nothing to deliver: no fee, and no fee without a line to tax it like. */
  @Test
  void nothingToDeliverPaysNoFee() {
    Quote empty = quote(List.of(), IN_TWO_TO_FOUR_DAYS, rule(4_900, null));
    Quote gone = quote(List.of(line(GONE, 1)), IN_TWO_TO_FOUR_DAYS, rule(4_900, null));

    assertThat(empty.deliveryFee()).isEqualTo(Charge.NONE);
    assertThat(empty.total()).isEqualTo(Money.ZERO);
    assertThat(empty.problems()).containsExactly(Problem.EMPTY_CART);
    assertThat(gone.deliveryFee()).isEqualTo(Charge.NONE);
    assertThat(gone.total()).isEqualTo(Money.ZERO);
    assertThat(gone.problems()).containsExactly(Problem.LINES_TO_CHANGE);
  }

  /** A line short of stock keeps its price in the total, so it counts towards free delivery too. */
  @Test
  void aLineShortOfStockCountsTowardsFreeDelivery() {
    Quote quote =
        Pricing.quote(
            LUCKNOW,
            List.of(line(PHONE, 2), line(CASE, 1)),
            List.of(PHONE, CASE),
            List.of(new Available(PHONE.sku(), 1), new Available(CASE.sku(), 5)),
            IN_TWO_TO_FOUR_DAYS,
            PaymentMethod.ONLINE,
            rule(4_900, 11_899_900L),
            IndianState.UTTAR_PRADESH,
            null);

    assertThat(quote.lines()).extracting(Quote.Line::stock).containsExactly(Stock.SHORT_OF_STOCK, Stock.IN_STOCK);
    assertThat(quote.deliveryFee()).isEqualTo(Charge.NONE);
  }

  /** With free delivery for every order, no value is told: nothing is free from it. */
  @Test
  void theValueFromWhichDeliveryIsFreeIsToldOnlyWhenDeliveryCostsSomething() {
    List<CartLine> cart = List.of(line(CASE, 1));

    assertThat(quote(cart, IN_TWO_TO_FOUR_DAYS, rule(4_900, 50_000L)).freeDeliveryFrom()).isEqualTo(new Money(50_000));
    assertThat(quote(cart, IN_TWO_TO_FOUR_DAYS, rule(0, 50_000L)).freeDeliveryFrom()).isNull();
    assertThat(quote(cart, IN_TWO_TO_FOUR_DAYS, rule(4_900, null)).freeDeliveryFrom()).isNull();
    assertThat(quote(cart, IN_TWO_TO_FOUR_DAYS).freeDeliveryFrom()).isNull();
    assertThat(quote(cart, IN_TWO_TO_FOUR_DAYS, rule(0, 50_000L)).deliveryFee()).isEqualTo(Charge.NONE);
  }

  /**
   * Coupons come with #162, which hands the engine a discount. The sums of the quote must already take it off: Rs 500
   * across the worked example is 49,580 paise on the phones and 420 on the case, and each line is taxed on what is
   * left.
   */
  @Test
  void theTotalIsTheLinesLessTheirDiscountAndTheFee() {
    List<TaxedLine> taxed =
        TaxEngine.order(
                List.of(
                    new PricedLine(new Money(11_800_000), new GstRate(1800)),
                    new PricedLine(new Money(99_900), new GstRate(1800))),
                new Money(50_000),
                Supply.WITHIN_STATE)
            .lines();
    Quote quote =
        new Quote(
            LUCKNOW,
            IN_TWO_TO_FOUR_DAYS,
            IndianState.UTTAR_PRADESH,
            Supply.WITHIN_STATE,
            List.of(
                new Quote.Line(PHONE, 2, Stock.IN_STOCK, taxed.get(0)),
                new Quote.Line(CASE, 1, Stock.IN_STOCK, taxed.get(1))),
            new Quote.Coupon("SAVE500", CouponOutcome.APPLIES, null),
            Charge.NONE,
            null,
            PaymentMethod.ONLINE,
            false,
            List.of());

    assertThat(taxed).extracting(line -> line.discount().paise()).containsExactly(49_580L, 420L);
    assertThat(sums(quote))
        .containsExactly(11_899_900L, 50_000L, 11_849_900L, 10_042_288L, 903_807L, 903_805L, 0L, 1_807_612L);
    assertThat(quote.taxable().plus(quote.tax())).isEqualTo(quote.total());
  }

  @Test
  void aStockOfNoneOneOrMoreIsSaidInWords() {
    assertThat(Pricing.stockOf(0, 1)).isEqualTo(Stock.OUT_OF_STOCK);
    assertThat(Pricing.stockOf(-1, 1)).isEqualTo(Stock.OUT_OF_STOCK);
    assertThat(Pricing.stockOf(1, 2)).isEqualTo(Stock.SHORT_OF_STOCK);
    assertThat(Pricing.stockOf(2, 2)).isEqualTo(Stock.IN_STOCK);
    assertThat(Pricing.stockOf(3, 2)).isEqualTo(Stock.IN_STOCK);
  }

  @Test
  void aLineHasAPriceExactlyWhenItIsOnSale() {
    TaxedLine taxed = TaxEngine.line(new Money(99_900), new GstRate(1800), Supply.WITHIN_STATE);

    assertThatThrownBy(() -> new Quote.Line(GONE, 1, Stock.NOT_ON_SALE, taxed))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Quote.Line(CASE, 1, Stock.IN_STOCK, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** goods, discount, total, taxable, CGST, SGST, IGST and all the tax, in paise. */
  private static List<Long> sums(Quote quote) {
    return List.of(
        quote.goods().paise(),
        quote.discount().paise(),
        quote.total().paise(),
        quote.taxable().paise(),
        quote.cgst().paise(),
        quote.sgst().paise(),
        quote.igst().paise(),
        quote.tax().paise());
  }

  private static Quote quote(List<CartLine> cart, DeliveryEstimate delivery) {
    return quote(cart, delivery, DeliveryFeeRule.FREE);
  }

  private static Quote quote(List<CartLine> cart, DeliveryEstimate delivery, DeliveryFeeRule fee) {
    List<CatalogVersion> known =
        cart.stream()
            .map(CartLine::sku)
            .flatMap(sku -> List.of(PHONE, CASE, GONE).stream().filter(version -> version.sku().equals(sku)))
            .toList();
    return Pricing.quote(
        LUCKNOW,
        cart,
        known,
        plenty(known.toArray(CatalogVersion[]::new)),
        delivery,
        PaymentMethod.ONLINE,
        fee,
        IndianState.UTTAR_PRADESH,
        null);
  }

  /**
   * The worked example of the skill polluxkart-commerce, section 4: Rs 2,999 at 18% and Rs 499 at 5%, and Rs 500 off.
   * The discount is split by the largest remainder before each line's GST, and every paisa adds up.
   */
  @Test
  void aCouponComesOffTheGoodsSplitAcrossTheLinesBeforeTheirGst() {
    CatalogVersion earbuds = version("Galaxy Buds", 2_999_00, 1800, true);
    CatalogVersion cable = version("USB Cable", 499_00, 500, true);

    Quote quote =
        quoteWith(
            List.of(line(earbuds, 1), line(cable, 1)),
            List.of(earbuds, cable),
            applies("SAVE500", fixed(50_000)),
            DeliveryFeeRule.FREE);

    assertThat(quote.coupon()).isEqualTo(new Quote.Coupon("SAVE500", CouponOutcome.APPLIES, null));
    assertThat(quote.lines().get(0).taxed())
        .isEqualTo(
            new TaxedLine(
                new Money(299_900),
                new Money(42_867),
                new GstRate(1800),
                new Money(217_825),
                new Money(19_604),
                new Money(19_604),
                Money.ZERO));
    assertThat(quote.lines().get(1).taxed())
        .isEqualTo(
            new TaxedLine(
                new Money(49_900),
                new Money(7_133),
                new GstRate(500),
                new Money(40_730),
                new Money(1_019),
                new Money(1_018),
                Money.ZERO));
    assertThat(sums(quote))
        .containsExactly(349_800L, 50_000L, 299_800L, 258_555L, 20_623L, 20_622L, 0L, 41_245L);
    assertThat(quote.problems()).isEmpty();
  }

  /** The share comes from the coupon's own terms, with its maximum, and never off the delivery fee. */
  @Test
  void aPercentCouponTakesItsShareUpToItsMaximumAndLeavesTheFee() {
    var tenPercent = new CouponTerms(CouponKind.PERCENT, 10, null, null, null);
    var tenPercentUpTo5000 = new CouponTerms(CouponKind.PERCENT, 10, null, null, new Money(500_000));

    Quote share =
        quoteWith(
            List.of(line(PHONE, 2), line(CASE, 1)), List.of(PHONE, CASE), applies("TEN", tenPercent), rule(4_900, null));
    Quote capped =
        quoteWith(
            List.of(line(PHONE, 2), line(CASE, 1)),
            List.of(PHONE, CASE),
            applies("TEN", tenPercentUpTo5000),
            rule(4_900, null));

    assertThat(share.discount()).isEqualTo(new Money(1_189_990));
    assertThat(capped.discount()).isEqualTo(new Money(500_000));
    assertThat(share.deliveryFee().amount()).isEqualTo(new Money(4_900));
    assertThat(share.total()).isEqualTo(new Money(11_899_900 - 1_189_990 + 4_900));
    assertThat(capped.total()).isEqualTo(new Money(11_899_900 - 500_000 + 4_900));
  }

  /**
   * The free-delivery value is compared with what the shopper pays for the goods, after the discount: one rupee off
   * goods of exactly the value takes them below it, and the fee comes back. The planted mistake "the value is
   * compared before the discount" of #132 needed a coupon to be seen.
   */
  @Test
  void aCouponCanTakeTheGoodsBelowTheFreeDeliveryValue() {
    DeliveryFeeRule freeFromTheGoods = rule(4_900, 11_899_900L);
    List<CartLine> cart = List.of(line(PHONE, 2), line(CASE, 1));

    Quote without = quoteWith(cart, List.of(PHONE, CASE), null, freeFromTheGoods);
    Quote with = quoteWith(cart, List.of(PHONE, CASE), applies("ONE", fixed(100)), freeFromTheGoods);

    assertThat(without.deliveryFee()).isEqualTo(Charge.NONE);
    assertThat(with.discount()).isEqualTo(new Money(100));
    assertThat(with.deliveryFee().amount()).isEqualTo(new Money(4_900));
    assertThat(with.total()).isEqualTo(new Money(11_899_900 - 100 + 4_900));
    assertThat(with.freeDeliveryFrom()).isEqualTo(new Money(11_899_900));
  }

  /** However large the coupon, the goods still cost one rupee, the least that Razorpay takes. */
  @Test
  void aCouponLeavesOneRupeeOfTheGoodsToPay() {
    Quote quote =
        quoteWith(List.of(line(CASE, 1)), List.of(CASE), applies("BIG", fixed(10_000_000)), DeliveryFeeRule.FREE);

    assertThat(quote.discount()).isEqualTo(new Money(99_800));
    assertThat(quote.total()).isEqualTo(CouponTerms.LEAST_TO_PAY);
    assertThat(quote.taxable().plus(quote.tax())).isEqualTo(quote.total());
  }

  /** A code that does not work takes nothing off, says why, and stops the order until it is taken out. */
  @ParameterizedTest
  @CsvSource({"NOT_FOUND", "PAUSED", "NOT_STARTED", "EXPIRED", "USED_UP", "ALREADY_USED"})
  void aCouponThatDoesNotWorkTakesNothingOffAndStopsTheOrder(CouponOutcome why) {
    Quote quote =
        quoteWith(
            List.of(line(PHONE, 1)), List.of(PHONE), CouponCheck.refused("SAVE10", why), DeliveryFeeRule.FREE);

    assertThat(quote.coupon()).isEqualTo(new Quote.Coupon("SAVE10", why, null));
    assertThat(quote.discount()).isEqualTo(Money.ZERO);
    assertThat(quote.total()).isEqualTo(new Money(5_900_000));
    assertThat(quote.problems()).containsExactly(Problem.COUPON_REFUSED);
    assertThat(quote.canBePlaced()).isFalse();
  }

  /** Goods of exactly the minimum take the coupon; one paisa less is told the minimum. */
  @Test
  void belowTheMinimumOrderTheCouponSaysWhatTheGoodsMustComeTo() {
    var fromTheGoods = new CouponTerms(CouponKind.FIXED, null, new Money(50_000), new Money(5_900_000), null);
    var fromOnePaisaMore = new CouponTerms(CouponKind.FIXED, null, new Money(50_000), new Money(5_900_001), null);

    Quote reaches =
        quoteWith(List.of(line(PHONE, 1)), List.of(PHONE), applies("MIN", fromTheGoods), DeliveryFeeRule.FREE);
    Quote below =
        quoteWith(List.of(line(PHONE, 1)), List.of(PHONE), applies("MIN", fromOnePaisaMore), DeliveryFeeRule.FREE);

    assertThat(reaches.discount()).isEqualTo(new Money(50_000));
    assertThat(reaches.problems()).isEmpty();
    assertThat(below.coupon())
        .isEqualTo(new Quote.Coupon("MIN", CouponOutcome.BELOW_MINIMUM, new Money(5_900_001)));
    assertThat(below.discount()).isEqualTo(Money.ZERO);
    assertThat(below.problems()).containsExactly(Problem.COUPON_REFUSED);
  }

  /** A line that is not on sale counts in no sum, so neither in the goods that the coupon looks at. */
  @Test
  void aLineNotOnSaleIsNoPartOfTheGoodsOfTheCoupon() {
    var tenPercent = new CouponTerms(CouponKind.PERCENT, 10, null, null, null);

    Quote quote =
        quoteWith(
            List.of(line(GONE, 1), line(CASE, 1)),
            List.of(GONE, CASE),
            applies("TEN", tenPercent),
            DeliveryFeeRule.FREE);

    assertThat(quote.discount()).isEqualTo(new Money(9_990));
    assertThat(quote.lines().get(0).taxed()).isNull();
    assertThat(quote.problems()).containsExactly(Problem.LINES_TO_CHANGE);
  }

  @Test
  void aCouponOfAQuoteNamesItsMinimumExactlyWhenTheGoodsAreBelowIt() {
    assertThatThrownBy(() -> new Quote.Coupon("MIN", CouponOutcome.BELOW_MINIMUM, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Quote.Coupon("MIN", CouponOutcome.APPLIES, new Money(1)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Quote quoteWith(
      List<CartLine> cart, List<CatalogVersion> known, CouponCheck coupon, DeliveryFeeRule fee) {
    return Pricing.quote(
        LUCKNOW,
        cart,
        known,
        plenty(known.toArray(CatalogVersion[]::new)),
        IN_TWO_TO_FOUR_DAYS,
        PaymentMethod.ONLINE,
        fee,
        IndianState.UTTAR_PRADESH,
        coupon);
  }

  private static CouponCheck applies(String code, CouponTerms terms) {
    return CouponCheck.applies(code, terms);
  }

  private static CouponTerms fixed(long paise) {
    return new CouponTerms(CouponKind.FIXED, null, new Money(paise), null, null);
  }

  private static DeliveryFeeRule rule(long fee, Long freeFrom) {
    return new DeliveryFeeRule(new Money(fee), freeFrom == null ? null : new Money(freeFrom));
  }

  /** The lines as the engine takes them: a version and its quantity, again and again. */
  private static List<PricedLine> priced(Object... versionsAndQuantities) {
    var lines = new java.util.ArrayList<PricedLine>();
    for (int i = 0; i < versionsAndQuantities.length; i += 2) {
      var version = (CatalogVersion) versionsAndQuantities[i];
      lines.add(
          new PricedLine(
              version.price().times((Integer) versionsAndQuantities[i + 1]), new GstRate(version.gstRateBps())));
    }
    return lines;
  }

  private static List<Available> plenty(CatalogVersion... versions) {
    return List.of(versions).stream()
        .filter(CatalogVersion::onSale)
        .map(version -> new Available(version.sku(), 50))
        .toList();
  }

  private static TaxedLine taxed(long amount, int rate, long taxable, long cgst, long sgst, long igst) {
    return new TaxedLine(
        new Money(amount),
        Money.ZERO,
        new GstRate(rate),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  private static CartLine line(CatalogVersion version, int quantity) {
    return new CartLine(version.sku(), quantity);
  }

  private static CatalogVersion version(String name, long pricePaise, int rate, boolean onSale) {
    return new CatalogVersion(
        new SkuId(UUID.randomUUID()),
        onSale,
        name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'),
        name,
        "Samsung",
        "",
        Map.of(),
        new Money(pricePaise),
        new Money(pricePaise),
        0,
        null,
        onSale ? "8517" : null,
        onSale ? rate : null);
  }

  private static DeliveryAddress address(IndianState state) {
    return new DeliveryAddress(
        "Priya Sharma", "9876543210", "12 Lotus Apartments", null, null, "Somewhere", state, "226001");
  }
}
