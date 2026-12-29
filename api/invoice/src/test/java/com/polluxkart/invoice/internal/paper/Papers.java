package com.polluxkart.invoice.internal.paper;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Buyer;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Payment;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.PrintedChallan;
import com.polluxkart.invoice.internal.PrintedCreditNote;
import com.polluxkart.invoice.internal.PrintedInvoice;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import javax.imageio.ImageIO;

/** Invoices, credit notes and delivery challans to print. Every shop, person and GSTIN is made up. */
final class Papers {

  static final IndianState UP = IndianState.UTTAR_PRADESH;
  static final IndianState KARNATAKA = IndianState.KARNATAKA;

  /** 0:29 on 25 December in India, where the server's clock still says the 24th. */
  static final Instant ISSUED = Instant.parse("2026-12-24T18:59:00.123456Z");

  /** 23:59 on 21 December in India. */
  static final Instant ORDERED = Instant.parse("2026-12-21T18:29:59Z");

  /** 0:10 on 3 January in India, where the server's clock still says the 2nd. */
  static final Instant TAKEN_BACK = Instant.parse("2027-01-02T18:40:00.654321Z");

  /** 0:15 on 10 January in India, where the server's clock still says the 9th. */
  static final Instant SENT_AGAIN = Instant.parse("2027-01-09T18:45:00.246810Z");

  private static final byte[] SIGNATURE = signature();

  private Papers() {}

  static PrintedInvoice of(Payment payment, Buyer buyer, Line... lines) {
    return new PrintedInvoice(
        new UUID(1, 2),
        "PK/26-27/000123",
        ISSUED,
        new TaxSettings.Details(
            "Example Traders", "09AAAAA0000A1Z0", "1 Example Road", "Example Market", "Lucknow", "226001", "PK"),
        SIGNATURE,
        new IssueInvoice(
            new OrderId(new UUID(3, 4)),
            "PK2612-00042",
            ORDERED,
            payment,
            buyer,
            UP,
            buyer.state(),
            List.of(lines),
            sum(lines, Line::discount),
            sum(lines, line -> line.amount().minus(line.discount())),
            sum(lines, Line::taxable),
            sum(lines, Line::cgst),
            sum(lines, Line::sgst),
            sum(lines, Line::igst)));
  }

  /** The credit note that takes this invoice back. */
  static PrintedCreditNote takingBack(PrintedInvoice invoice, CreditNoteReason reason) {
    return new PrintedCreditNote(new UUID(5, 6), "CN/26-27/000012", TAKEN_BACK, reason, invoice);
  }

  /** The delivery challan that sends the goods of this invoice again, by the same shop, with its lines of goods. */
  static PrintedChallan sentAgain(PrintedInvoice invoice) {
    var goods = new ArrayList<PrintedChallan.Goods>();
    List<Line> lines = invoice.asked().lines();
    for (int position = 1; position <= lines.size(); position++) {
      Line line = lines.get(position - 1);
      if (line.kind() == Kind.GOODS) {
        goods.add(new PrintedChallan.Goods(position, line.product(), line.quantity(), line.taxable()));
      }
    }
    TaxSettings.Details seller = invoice.seller();
    return new PrintedChallan(
        new UUID(7, 8),
        "DC/26-27/000001",
        SENT_AGAIN,
        invoice.asked().shop(),
        new TaxSettings.Details(
            seller.legalName(),
            seller.gstin(),
            seller.addressLine1(),
            seller.addressLine2(),
            seller.city(),
            seller.pincode(),
            "DC"),
        SIGNATURE,
        invoice.number(),
        invoice.issuedAt(),
        invoice.asked().orderNumber(),
        invoice.asked().buyer(),
        invoice.asked().placeOfSupply(),
        List.copyOf(goods),
        goods.stream().map(PrintedChallan.Goods::taxable).reduce(Money.ZERO, Money::plus));
  }

  static Buyer priyaIn(IndianState state) {
    return new Buyer("Priya Sharma", "Flat 4B, Lotus Apartments", "Baner Road", "Somewhere", state, "411045");
  }

  /** The tax is given, not worked out here: these are the examples of data-model.md. */
  static Line goods(
      Product product, int rate, long price, int quantity, long discount, long taxable, long cgst, long sgst, long igst) {
    return new Line(
        Kind.GOODS,
        product,
        rate,
        new Money(price),
        quantity,
        new Money(price * quantity),
        new Money(discount),
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        new Money(igst));
  }

  static Line fee(Kind kind, int rate, long amount, long taxable, long cgst, long sgst) {
    return new Line(
        kind,
        null,
        rate,
        new Money(amount),
        1,
        new Money(amount),
        Money.ZERO,
        new Money(taxable),
        new Money(cgst),
        new Money(sgst),
        Money.ZERO);
  }

  static Product phone(String name) {
    return new Product(name, "Samsung", "Black, 256 GB", "85171300");
  }

  private static Money sum(Line[] lines, Function<Line, Money> part) {
    return List.of(lines).stream().map(part).reduce(Money.ZERO, Money::plus);
  }

  /** A line that looks like one of a pen. */
  private static byte[] signature() {
    var picture = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
    var pen = picture.createGraphics();
    pen.setColor(Color.WHITE);
    pen.fillRect(0, 0, 400, 200);
    pen.setColor(Color.BLUE);
    pen.setStroke(new BasicStroke(5));
    pen.drawArc(40, 40, 120, 120, 0, 270);
    pen.drawArc(140, 60, 200, 80, 180, 270);
    pen.dispose();
    var file = new ByteArrayOutputStream();
    try {
      ImageIO.write(picture, "jpeg", file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return file.toByteArray();
  }
}
