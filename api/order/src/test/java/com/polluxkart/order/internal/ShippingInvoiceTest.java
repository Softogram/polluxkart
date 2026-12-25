package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The invoice of an order as shipping builds it (#149): each line of goods as the order kept it, and each fee as one
 * line for each GST rate of the goods, split as the quote split it. The amounts of the fees are those of ChargeTest.
 * The ids are those of docs/design/test/issue-149-pack-and-ship.md.
 */
class ShippingInvoiceTest {

  private static final OrderId ORDER = new OrderId(UUID.fromString("00000000-0000-4000-8000-000000000149"));

  private static final Instant PLACED = Instant.parse("2026-12-25T06:30:00Z");

  private static final GstRate EIGHTEEN = new GstRate(1800);
  private static final GstRate FIVE = new GstRate(500);

  /** U1: one rate, a delivery fee and a fee for cash: a line for each, and the sums are the order's. */
  @Test
  void anOrderOfOneRateHasALineForEachFee() {
    var phone = goods("Galaxy A56", 2_999_900, 1, EIGHTEEN, Supply.WITHIN_STATE);
    var stored =
        stored(
            List.of(phone),
            Charge.of(new Money(4_900), priced(phone), Supply.WITHIN_STATE),
            Charge.of(new Money(2_900), priced(phone), Supply.WITHIN_STATE),
            IndianState.UTTAR_PRADESH);

    IssueInvoice invoice = ShippingInvoice.of(ORDER, stored);

    assertThat(invoice.lines())
        .extracting(IssueInvoice.Line::kind, IssueInvoice.Line::gstRateBps, IssueInvoice.Line::amount)
        .containsExactly(
            tuple(Kind.GOODS, 1800, new Money(2_999_900)),
            tuple(Kind.DELIVERY_FEE, 1800, new Money(4_900)),
            tuple(Kind.CASH_FEE, 1800, new Money(2_900)));
    IssueInvoice.Line delivery = invoice.lines().get(1);
    assertThat(List.of(delivery.taxable(), delivery.cgst(), delivery.sgst(), delivery.igst()))
        .containsExactly(new Money(4_153), new Money(374), new Money(373), Money.ZERO);
    assertThat(delivery.product()).isNull();
    assertThat(delivery.quantity()).isOne();
    assertThat(invoice.total()).isEqualTo(stored.total()).isEqualTo(new Money(2_999_900 + 4_900 + 2_900));
    assertThat(invoice.taxable()).isEqualTo(stored.taxable());
    assertThat(invoice.orderNumber()).isEqualTo("PK0001-00149");
    assertThat(invoice.orderedAt()).as("the invoice names the day of the order (#156)").isEqualTo(PLACED);
    assertThat(invoice.payment()).isEqualTo(IssueInvoice.Payment.CASH_ON_DELIVERY);
    assertThat(invoice.buyer().state()).isEqualTo(IndianState.UTTAR_PRADESH);
    IssueInvoice.Line goods = invoice.lines().getFirst();
    assertThat(goods.product()).isEqualTo(new IssueInvoice.Product("Galaxy A56", "Samsung", "Black", "85171300"));
    assertThat(List.of(goods.taxable(), goods.cgst(), goods.sgst()))
        .containsExactly(phone.taxable(), phone.cgst(), phone.sgst());
  }

  /**
   * U2: goods of two rates and a delivery fee: two lines of the fee, one for each rate, whose sums are the kept fee's
   * value and taxes to the paisa; inside one state and between two.
   */
  @Test
  void aFeeWithGoodsOfTwoRatesIsALineForEachRate() {
    for (Supply supply : List.of(Supply.WITHIN_STATE, Supply.BETWEEN_STATES)) {
      var covered = goods("Case", 299_900, 1, EIGHTEEN, supply);
      var cable = goods("Cable", 49_900, 1, FIVE, supply);
      var delivery = Charge.of(new Money(4_900), priced(covered, cable), supply);
      var buyer = supply == Supply.WITHIN_STATE ? IndianState.UTTAR_PRADESH : IndianState.MADHYA_PRADESH;

      IssueInvoice invoice = ShippingInvoice.of(ORDER, stored(List.of(covered, cable), delivery, Charge.NONE, buyer));

      List<IssueInvoice.Line> fees = invoice.lines().subList(2, invoice.lines().size());
      assertThat(fees)
          .extracting(IssueInvoice.Line::kind, IssueInvoice.Line::gstRateBps, IssueInvoice.Line::amount)
          .containsExactly(
              tuple(Kind.DELIVERY_FEE, 1800, new Money(4_201)), tuple(Kind.DELIVERY_FEE, 500, new Money(699)));
      assertThat(sum(fees, IssueInvoice.Line::taxable)).isEqualTo(delivery.taxable());
      assertThat(sum(fees, IssueInvoice.Line::cgst)).isEqualTo(delivery.cgst());
      assertThat(sum(fees, IssueInvoice.Line::sgst)).isEqualTo(delivery.sgst());
      assertThat(sum(fees, IssueInvoice.Line::igst)).isEqualTo(delivery.igst());
    }
    var covered = goods("Case", 299_900, 1, EIGHTEEN, Supply.WITHIN_STATE);
    var cable = goods("Cable", 49_900, 1, FIVE, Supply.WITHIN_STATE);
    var fees =
        ShippingInvoice.of(
                ORDER,
                stored(
                    List.of(covered, cable),
                    Charge.of(new Money(4_900), priced(covered, cable), Supply.WITHIN_STATE),
                    Charge.NONE,
                    IndianState.UTTAR_PRADESH))
            .lines();
    assertThat(fees.get(2).taxable()).isEqualTo(new Money(3_560));
    assertThat(fees.get(3).taxable()).isEqualTo(new Money(666));
  }

  /** U3: a fee of nothing has no line, and nor has a share of one rate that is nothing. */
  @Test
  void nothingIsNoLine() {
    var phone = goods("Galaxy A56", 2_999_900, 1, EIGHTEEN, Supply.WITHIN_STATE);
    IssueInvoice paidOnline =
        ShippingInvoice.of(ORDER, stored(List.of(phone), Charge.NONE, Charge.NONE, IndianState.UTTAR_PRADESH));
    assertThat(paidOnline.lines()).extracting(IssueInvoice.Line::kind).containsExactly(Kind.GOODS);

    // A fee of one rupee beside a line of one paisa: the paisa's share of the fee is nothing.
    var tiny = goods("Sticker", 1, 1, FIVE, Supply.WITHIN_STATE);
    var big = goods("Case", 299_900, 1, EIGHTEEN, Supply.WITHIN_STATE);
    var delivery = Charge.of(new Money(100), priced(big, tiny), Supply.WITHIN_STATE);
    IssueInvoice invoice =
        ShippingInvoice.of(ORDER, stored(List.of(big, tiny), delivery, Charge.NONE, IndianState.UTTAR_PRADESH));

    assertThat(invoice.lines())
        .extracting(IssueInvoice.Line::kind, IssueInvoice.Line::gstRateBps, IssueInvoice.Line::amount)
        .containsExactly(
            tuple(Kind.GOODS, 1800, new Money(299_900)),
            tuple(Kind.GOODS, 500, new Money(1)),
            tuple(Kind.DELIVERY_FEE, 1800, new Money(100)));
  }

  /** U4: a kept fee whose taxes do not split as the quote split them, or totals that do not add up, are refused. */
  @Test
  void anOrderThatDoesNotAddUpIsRefused() {
    var covered = goods("Case", 299_900, 1, EIGHTEEN, Supply.WITHIN_STATE);
    var cable = goods("Cable", 49_900, 1, FIVE, Supply.WITHIN_STATE);
    // As if the fee were taxed at 18% alone.
    var wrong = new Charge(new Money(4_900), new Money(4_153), new Money(374), new Money(373), Money.ZERO);

    assertThatThrownBy(
            () ->
                ShippingInvoice.of(
                    ORDER, stored(List.of(covered, cable), wrong, Charge.NONE, IndianState.UTTAR_PRADESH)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("PK0001-00149")
        .hasMessageContaining("does not split by rate");

    var right = stored(List.of(covered), Charge.NONE, Charge.NONE, IndianState.UTTAR_PRADESH);
    var offByOne =
        new ShippingInvoice.Stored(
            right.number(),
            right.placedAt(),
            right.payment(),
            right.deliverTo(),
            right.line1(),
            right.line2(),
            right.city(),
            right.buyerState(),
            right.pincode(),
            right.shop(),
            right.placeOfSupply(),
            right.lines(),
            right.discount(),
            right.total().plus(new Money(1)),
            right.taxable(),
            right.cgst(),
            right.sgst(),
            right.igst(),
            right.delivery(),
            right.cashFee());
    assertThatThrownBy(() -> ShippingInvoice.of(ORDER, offByOne))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("does not add up");
  }

  /** U7: a line's share of a coupon stands on its line, taxed on what is left, and the invoice's discount is theirs. */
  @Test
  void theDiscountOfALineStandsOnItsLine() {
    var amount = new Money(299_900);
    var share = new Money(42_867);
    TaxedLine taxed = TaxEngine.line(amount.minus(share), EIGHTEEN, Supply.WITHIN_STATE);
    var covered =
        new ShippingInvoice.Line(
            "Case",
            "Spigen",
            "Clear",
            "39269099",
            EIGHTEEN,
            amount,
            1,
            amount,
            share,
            taxed.taxable(),
            taxed.cgst(),
            taxed.sgst(),
            taxed.igst());

    IssueInvoice invoice =
        ShippingInvoice.of(ORDER, stored(List.of(covered), Charge.NONE, Charge.NONE, IndianState.UTTAR_PRADESH));

    IssueInvoice.Line line = invoice.lines().getFirst();
    assertThat(line.discount()).isEqualTo(share);
    assertThat(line.taxable()).isEqualTo(taxed.taxable());
    assertThat(invoice.discount()).isEqualTo(share);
    assertThat(invoice.total()).isEqualTo(new Money(299_900 - 42_867));
  }

  /** A line of goods as the quote taxed it, without a discount. */
  private static ShippingInvoice.Line goods(String name, long unitPaise, int quantity, GstRate rate, Supply supply) {
    var amount = new Money(unitPaise).times(quantity);
    TaxedLine taxed = TaxEngine.line(amount, rate, supply);
    return new ShippingInvoice.Line(
        name,
        "Samsung",
        "Black",
        "85171300",
        rate,
        new Money(unitPaise),
        quantity,
        amount,
        Money.ZERO,
        taxed.taxable(),
        taxed.cgst(),
        taxed.sgst(),
        taxed.igst());
  }

  private static List<PricedLine> priced(ShippingInvoice.Line... lines) {
    return List.of(lines).stream().map(line -> new PricedLine(line.amount(), line.rate())).toList();
  }

  /** An order of a shop in Uttar Pradesh, delivered to this state, whose totals are those of its lines and fees. */
  private static ShippingInvoice.Stored stored(
      List<ShippingInvoice.Line> lines, Charge delivery, Charge cash, IndianState buyer) {
    Money total = delivery.amount().plus(cash.amount());
    Money discount = Money.ZERO;
    Money taxable = delivery.taxable().plus(cash.taxable());
    Money cgst = delivery.cgst().plus(cash.cgst());
    Money sgst = delivery.sgst().plus(cash.sgst());
    Money igst = delivery.igst().plus(cash.igst());
    for (ShippingInvoice.Line line : lines) {
      total = total.plus(line.amount().minus(line.discount()));
      discount = discount.plus(line.discount());
      taxable = taxable.plus(line.taxable());
      cgst = cgst.plus(line.cgst());
      sgst = sgst.plus(line.sgst());
      igst = igst.plus(line.igst());
    }
    return new ShippingInvoice.Stored(
        "PK0001-00149",
        PLACED,
        PaymentMethod.CASH_ON_DELIVERY,
        "Priya Sharma",
        "12 Hazratganj",
        null,
        "Lucknow",
        buyer,
        "226001",
        IndianState.UTTAR_PRADESH,
        buyer,
        lines,
        discount,
        total,
        taxable,
        cgst,
        sgst,
        igst,
        delivery,
        cash);
  }

  private static Money sum(List<IssueInvoice.Line> lines, java.util.function.Function<IssueInvoice.Line, Money> part) {
    return lines.stream().map(part).reduce(Money.ZERO, Money::plus);
  }
}
