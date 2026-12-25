package com.polluxkart.invoice.internal.paper;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.invoice.internal.PrintedInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Every word and amount on the PDF of an invoice, ready to be put in its place by {@code invoice.html}. It copies the
 * amounts of the invoice and works none out. A credit note says the same of the invoice that it takes back, and has
 * {@link TakingBack} beside it. It is public because the template reads it.
 *
 * @param withinState the tax is CGST and SGST. Otherwise it is IGST
 * @param discounted some line has a discount, so the table has a column for it
 */
public record Paper(
    String number,
    String issuedOn,
    String orderNumber,
    String orderedOn,
    String payment,
    String placeOfSupply,
    String gstin,
    Typed sellerName,
    List<Typed> sellerAddress,
    Typed buyerName,
    List<Typed> buyerAddress,
    boolean withinState,
    boolean discounted,
    Widths widths,
    List<Row> rows,
    Amounts sums,
    String total,
    String inWords) {

  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH).withZone(FinancialYear.INDIA);

  /** The size of the letters, and how wide each place is, in points. They follow {@code parts.html}. */
  private static final float LETTERS = 8.5f;

  private static final float NAME = 10;
  private static final float ADDRESS_WIDTH = 240;

  /**
   * One line of the table.
   *
   * @param detail the brand and the choices. Null for a fee
   * @param hsn null for a fee, which is no kind of goods
   * @param quantity such as "2 PCS", the tax office's short name for pieces. Empty for a fee
   * @param half the rate of CGST, which is also that of SGST
   */
  public record Row(
      int position,
      Typed name,
      @Nullable Typed detail,
      @Nullable String hsn,
      String quantity,
      String price,
      Amounts amounts,
      String rate,
      String half) {}

  /** @param total what the buyer pays, GST included */
  public record Amounts(String discount, String taxable, String cgst, String sgst, String igst, String total) {}

  /**
   * How wide the columns of amounts are, in points, so that the largest amount of each fits, and what is left for the
   * item.
   */
  public record Widths(
      float item, float price, float discount, float taxable, float cgst, float sgst, float igst, float total) {

    /** From one margin of A4 to the other, less the space around the text of the columns, and the first and third. */
    private static final float FOR_ALL = 521 - 6 - 20 - 40;

    private static final float SPACE = 6;

    /** The words above a column need this much. */
    private static final float LEAST = 40;

    static Widths of(IssueInvoice asked) {
      boolean withinState = asked.shop() == asked.placeOfSupply();
      float price = widthOf(asked.lines().stream().map(Line::unitPrice).reduce(Money.ZERO, Widths::larger));
      float discount = asked.discount().equals(Money.ZERO) ? 0 : widthOf(asked.discount());
      float taxable = widthOf(asked.taxable());
      float cgst = withinState ? widthOf(asked.cgst()) : 0;
      float sgst = withinState ? widthOf(asked.sgst()) : 0;
      float igst = withinState ? 0 : widthOf(asked.igst());
      float total = widthOf(asked.total());
      float item = FOR_ALL;
      for (float column : new float[] {price, discount, taxable, cgst, sgst, igst, total}) {
        item -= column == 0 ? 0 : column + SPACE;
      }
      return new Widths(item, price, discount, taxable, cgst, sgst, igst, total);
    }

    private static Money larger(Money one, Money other) {
      return one.compareTo(other) > 0 ? one : other;
    }

    /** With the widest digit of the semi-bold font at 8 points, 5.33, and its comma and point, 2.55. */
    private static float widthOf(Money amount) {
      double width = amount.grouped().chars().mapToDouble(sign -> Character.isDigit(sign) ? 5.33 : 2.55).sum();
      return Math.max(LEAST, (float) Math.ceil(width));
    }
  }

  /** The day in India, such as 25 December 2026. */
  static String day(Instant moment) {
    return DAY.format(moment);
  }

  static Paper of(PrintedInvoice invoice) {
    IssueInvoice asked = invoice.asked();
    var widths = Widths.of(asked);
    var seller = invoice.seller();
    var buyer = asked.buyer();
    return new Paper(
        invoice.number(),
        day(invoice.issuedAt()),
        asked.orderNumber(),
        day(asked.orderedAt()),
        switch (asked.payment()) {
          case ONLINE -> "Online";
          case CASH_ON_DELIVERY -> "Cash on delivery";
        },
        withCode(asked.placeOfSupply()),
        seller.gstin(),
        Typed.of(seller.legalName(), NAME, ADDRESS_WIDTH),
        address(seller.addressLine1(), seller.addressLine2(), seller.city(), seller.pincode(), asked.shop()),
        Typed.of(buyer.name(), NAME, ADDRESS_WIDTH),
        address(buyer.line1(), buyer.line2(), buyer.city(), buyer.pincode(), buyer.state()),
        asked.shop() == asked.placeOfSupply(),
        !asked.discount().equals(Money.ZERO),
        widths,
        rows(asked.lines(), widths.item()),
        new Amounts(
            asked.discount().grouped(),
            asked.taxable().grouped(),
            asked.cgst().grouped(),
            asked.sgst().grouped(),
            asked.igst().grouped(),
            asked.total().grouped()),
        "₹" + asked.total().grouped(),
        InWords.of(asked.total()));
  }

  private static List<Row> rows(List<Line> lines, float widest) {
    var rows = new ArrayList<Row>();
    for (Line line : lines) {
      var product = line.product();
      rows.add(
          new Row(
              rows.size() + 1,
              Typed.of(
                  switch (line.kind()) {
                    case GOODS -> Objects.requireNonNull(product).name();
                    case DELIVERY_FEE -> "Delivery fee";
                    case CASH_FEE -> "Fee for cash on delivery";
                  },
                  LETTERS,
                  widest),
              product == null
                  ? null
                  : Typed.of(
                      product.choices().isEmpty() ? product.brand() : product.brand() + ", " + product.choices(),
                      LETTERS,
                      widest),
              product == null ? null : product.hsnCode(),
              product == null ? "" : line.quantity() + " PCS",
              line.unitPrice().grouped(),
              new Amounts(
                  line.discount().grouped(),
                  line.taxable().grouped(),
                  line.cgst().grouped(),
                  line.sgst().grouped(),
                  line.igst().grouped(),
                  line.amount().minus(line.discount()).grouped()),
              percent(BigDecimal.valueOf(line.gstRateBps(), 2)),
              percent(BigDecimal.valueOf(line.gstRateBps() * 5L, 3))));
    }
    return rows;
  }

  private static List<Typed> address(
      String line1, @Nullable String line2, String city, String pincode, IndianState state) {
    return Stream.of(line1, line2, city + " " + pincode, withCode(state))
        .filter(Objects::nonNull)
        .map(line -> Typed.of(line, LETTERS, ADDRESS_WIDTH))
        .toList();
  }

  /** Such as "Uttar Pradesh (09)": the tax office knows a state by its number. */
  private static String withCode(IndianState state) {
    return state.inWords() + " (" + state.gstCode() + ")";
  }

  /** Such as 18% or 2.5%. */
  private static String percent(BigDecimal rate) {
    return rate.signum() == 0 ? "0%" : rate.stripTrailingZeros().toPlainString() + "%";
  }
}
