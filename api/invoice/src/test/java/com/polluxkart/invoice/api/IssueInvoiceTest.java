package com.polluxkart.invoice.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.polluxkart.invoice.api.IssueInvoice.Buyer;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Amounts that do not add up never become an invoice, because nobody could put it right. The ids are the plan's. */
class IssueInvoiceTest {

  private static final Product CABLE = new Product("USB-C cable", "Boat", "", "8544");
  private static final Money NONE = Money.ZERO;

  /** Rs 999 with 18% inside, less Rs 100: 89,900 paise are 76,186 and two halves of 13,714. */
  private static final Line GOODS =
      line(Kind.GOODS, CABLE, 1, 99_900, 10_000, 76_186, 6_857, 6_857, 0);

  /** Rs 49: 4,900 paise are 4,153, and 747 with the odd paisa in the CGST. */
  private static final Line FEE = line(Kind.DELIVERY_FEE, null, 1, 4_900, 0, 4_153, 374, 373, 0);

  /** A1 */
  @Test
  void whatAddsUpIsTaken() {
    IssueInvoice asked = asked(List.of(GOODS, FEE), 10_000, 94_800, 80_339, 7_231, 7_230, 0);

    assertThat(asked.lines()).containsExactly(GOODS, FEE);
    assertThat(asked.toString()).as("nobody's home belongs into a log").doesNotContain("Priya", "Lotus", "Lucknow");
  }

  /** A2: each amount of the whole, one paisa beside that of the lines. */
  @ParameterizedTest
  @ValueSource(strings = {"discount", "total", "taxable value", "CGST", "SGST", "IGST"})
  void aSumBesideThatOfTheLinesIsRefused(String wrong) {
    assertThatIllegalArgumentException()
        .isThrownBy(
            () ->
                asked(
                    List.of(GOODS, FEE),
                    10_000 + off("discount", wrong),
                    94_800 + off("total", wrong),
                    80_339 + off("taxable value", wrong),
                    7_231 + off("CGST", wrong),
                    7_230 + off("SGST", wrong),
                    off("IGST", wrong)))
        .withMessage("the " + wrong + " is not that of the lines together");
  }

  /** A3 */
  @Test
  void anInvoiceHasALineOfGoods() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> asked(List.of(FEE), 0, 4_900, 4_153, 374, 373, 0))
        .withMessage("an invoice has a line of goods");
    assertThatIllegalArgumentException().isThrownBy(() -> asked(List.of(), 0, 0, 0, 0, 0, 0));
  }

  /** A4: CGST and SGST inside one state, IGST between two. */
  @Test
  void theKindOfGstFitsThePlaceOfSupply() {
    var toKarnataka = line(Kind.GOODS, CABLE, 1, 99_900, 0, 84_661, 0, 0, 15_239);

    assertThat(asked(IndianState.KARNATAKA, List.of(toKarnataka), 0, 99_900, 84_661, 0, 0, 15_239).igst())
        .isEqualTo(new Money(15_239));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> asked(List.of(toKarnataka), 0, 99_900, 84_661, 0, 0, 15_239))
        .withMessageStartingWith("inside one state");
    var inside = line(Kind.GOODS, CABLE, 1, 99_900, 0, 84_661, 7_620, 7_619, 0);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> asked(IndianState.KARNATAKA, List.of(inside), 0, 99_900, 84_661, 7_620, 7_619, 0))
        .withMessageStartingWith("inside one state");
    var onlySgst = line(Kind.GOODS, CABLE, 1, 99_900, 0, 84_661, 0, 15_239, 0);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> asked(IndianState.KARNATAKA, List.of(onlySgst), 0, 99_900, 84_661, 0, 15_239, 0))
        .withMessageStartingWith("inside one state");
  }

  /** A5: the rules of one line. */
  @Test
  void aLineThatDoesNotAddUpIsRefused() {
    assertThatIllegalArgumentException()
        .as("goods without a product")
        .isThrownBy(() -> line(Kind.GOODS, null, 1, 99_900, 0, 84_661, 7_620, 7_619, 0));
    assertThatIllegalArgumentException()
        .as("a fee with a product")
        .isThrownBy(() -> line(Kind.CASH_FEE, CABLE, 1, 4_900, 0, 4_153, 374, 373, 0));
    assertThatIllegalArgumentException()
        .as("two fees in one line")
        .isThrownBy(() -> line(Kind.CASH_FEE, null, 2, 2_450, 0, 4_153, 374, 373, 0));
    assertThatIllegalArgumentException()
        .as("a fee with a discount")
        .isThrownBy(() -> line(Kind.DELIVERY_FEE, null, 1, 5_000, 100, 4_153, 374, 373, 0));
    assertThatIllegalArgumentException()
        .as("a fee of nothing")
        .isThrownBy(() -> line(Kind.DELIVERY_FEE, null, 1, 0, 0, 0, 0, 0, 0))
        .withMessageStartingWith("a line is worth something");
    assertThatIllegalArgumentException()
        .as("no piece of a product")
        .isThrownBy(() -> line(Kind.GOODS, CABLE, 0, 99_900, 0, 0, 0, 0, 0))
        .withMessageStartingWith("a line is worth something");
    assertThatIllegalArgumentException()
        .as("a paisa too much GST")
        .isThrownBy(() -> line(Kind.GOODS, CABLE, 1, 99_900, 0, 84_661, 7_620, 7_620, 0));
    assertThatIllegalArgumentException()
        .as("an amount that is not the price times the quantity")
        .isThrownBy(
            () ->
                new Line(
                    Kind.GOODS, CABLE, 1800, new Money(99_900), 2, new Money(99_900), NONE, new Money(84_661),
                    new Money(7_620), new Money(7_619), NONE));
  }

  private static long off(String amount, String wrong) {
    return amount.equals(wrong) ? 1 : 0;
  }

  private static Line line(
      Kind kind,
      Product product,
      int quantity,
      long price,
      long discount,
      long taxable,
      long cgst,
      long sgst,
      long igst) {
    return new Line(
        kind,
        product,
        1800,
        new Money(price),
        quantity,
        new Money(price * quantity),
        new Money(discount),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  private static IssueInvoice asked(
      List<Line> lines, long discount, long total, long taxable, long cgst, long sgst, long igst) {
    return asked(IndianState.UTTAR_PRADESH, lines, discount, total, taxable, cgst, sgst, igst);
  }

  private static IssueInvoice asked(
      IndianState place, List<Line> lines, long discount, long total, long taxable, long cgst, long sgst, long igst) {
    return new IssueInvoice(
        new OrderId(UUID.randomUUID()),
        "PK2612-00042",
        Instant.parse("2026-12-24T10:30:00Z"),
        IssueInvoice.Payment.ONLINE,
        new Buyer("Priya Sharma", "Flat 4B, Lotus Apartments", null, "Lucknow", place, "226001"),
        IndianState.UTTAR_PRADESH,
        place,
        lines,
        new Money(discount),
        new Money(total),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }
}
