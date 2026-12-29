package com.polluxkart.invoice.internal.paper;

import com.polluxkart.invoice.internal.PrintedChallan;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.List;

/**
 * Every word and amount on the PDF of a delivery challan (#434), ready to be put in its place by {@code
 * delivery-challan.html}: what Rule 55 of the CGST Rules lists for goods that move without a sale. It copies the amounts
 * of the challan and works none out. The parts that it shares with the invoice read the same names as on {@link Paper}.
 * It is public because the template reads it.
 *
 * @param invoiceNumber the invoice whose goods it sends again
 * @param placeOfSupply the state that the goods go to, with its code
 * @param valueWidth how wide the column of the taxable values is, in points, so that the largest fits
 * @param sum the value of all the goods, without the sign of the rupee
 * @param total the same with it, as the end of the paper shows it
 * @param note why the goods travel, and why no GST is charged
 */
public record Sending(
    String number,
    String issuedOn,
    String invoiceNumber,
    String invoiceIssuedOn,
    String orderNumber,
    String placeOfSupply,
    String gstin,
    Typed sellerName,
    List<Typed> sellerAddress,
    Typed buyerName,
    List<Typed> buyerAddress,
    float valueWidth,
    List<Row> rows,
    String sum,
    String total,
    String inWords,
    String note) {

  /**
   * One line of goods.
   *
   * @param detail the brand and the choices
   * @param quantity such as "2 PCS", the tax office's short name for pieces
   */
  public record Row(int position, Typed name, Typed detail, String hsn, String quantity, String taxable) {}

  static Sending of(PrintedChallan challan) {
    float valueWidth = Paper.Widths.widthOf(challan.value());
    float item = Paper.Widths.FOR_ALL - valueWidth - Paper.Widths.SPACE;
    TaxSettings.Details seller = challan.seller();
    var buyer = challan.buyer();
    return new Sending(
        challan.number(),
        Paper.day(challan.issuedAt()),
        challan.invoice(),
        Paper.day(challan.invoiceIssuedAt()),
        challan.orderNumber(),
        Paper.withCode(challan.placeOfSupply()),
        seller.gstin(),
        Typed.of(seller.legalName(), Paper.NAME, Paper.ADDRESS_WIDTH),
        Paper.address(seller.addressLine1(), seller.addressLine2(), seller.city(), seller.pincode(), challan.shop()),
        Typed.of(buyer.name(), Paper.NAME, Paper.ADDRESS_WIDTH),
        Paper.address(buyer.line1(), buyer.line2(), buyer.city(), buyer.pincode(), buyer.state()),
        valueWidth,
        rows(challan.lines(), item),
        challan.value().grouped(),
        "₹" + challan.value().grouped(),
        inWords(challan.value()),
        "Free replacement for invoice %s: no supply, so no GST is charged."
            .formatted(challan.invoice()));
  }

  private static List<Row> rows(List<PrintedChallan.Goods> lines, float widest) {
    var rows = new ArrayList<Row>();
    for (PrintedChallan.Goods line : lines) {
      var product = line.product();
      rows.add(
          new Row(
              rows.size() + 1,
              Typed.of(product.name(), Paper.LETTERS, widest),
              Typed.of(
                  product.choices().isEmpty() ? product.brand() : product.brand() + ", " + product.choices(),
                  Paper.LETTERS,
                  widest),
              product.hsnCode(),
              line.quantity() + " PCS",
              line.taxable().grouped()));
    }
    return rows;
  }

  /** Goods that a coupon made free are worth nothing, and the words say so. */
  private static String inWords(Money value) {
    return value.equals(Money.ZERO) ? "Rupees zero only" : InWords.of(value);
  }
}
