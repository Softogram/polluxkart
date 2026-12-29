package com.polluxkart.invoice.internal.gstr1;

import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.shared.IndianState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Made-up invoices, credit notes and delivery challans of a shop in Uttar Pradesh. Its GSTINs are made up too. */
final class Sales {

  static final String GSTIN = "09AAAAA0000A1Z0";
  static final String GSTIN_OF_KARNATAKA = "29AAAAA0000A1ZY";
  static final IndianState UP = IndianState.UTTAR_PRADESH;
  static final IndianState KARNATAKA = IndianState.KARNATAKA;
  static final String PHONES = "85171300";

  private Sales() {}

  /** At noon in India. */
  static Instant noon(String day) {
    return LocalDate.parse(day).atTime(12, 0).atZone(FinancialYear.INDIA).toInstant();
  }

  static Document invoice(int running, Instant issuedAt, IndianState place, Document.Line... lines) {
    var number = "PK/%s/%06d".formatted(yearOf(issuedAt), running);
    Amounts sums = sum(lines);
    return new Document(
        Document.Kind.INVOICE,
        GSTIN,
        number,
        running,
        issuedAt,
        new Document.Sale(number, issuedAt, sums.value()),
        UP,
        place,
        sums,
        List.of(lines));
  }

  /** Takes the whole invoice back, as every credit note of the shop does. */
  static Document creditNote(int running, Instant issuedAt, Document invoice) {
    return new Document(
        Document.Kind.CREDIT_NOTE,
        invoice.gstin(),
        "CN/%s/%06d".formatted(yearOf(issuedAt), running),
        running,
        issuedAt,
        invoice.sale(),
        invoice.shop(),
        invoice.placeOfSupply(),
        invoice.sums(),
        invoice.lines());
  }

  /** A delivery challan that sends goods worth this many paise again (#434). */
  static Challan challan(String gstin, int running, Instant issuedAt, long value) {
    return new Challan(gstin, "DC/%s/%06d".formatted(yearOf(issuedAt), running), running, issuedAt, value);
  }

  /** The same document of a shop with another GSTIN. */
  static Document under(String gstin, Document document) {
    return new Document(
        document.kind(),
        gstin,
        document.number(),
        document.running(),
        document.issuedAt(),
        document.sale(),
        document.shop(),
        document.placeOfSupply(),
        document.sums(),
        document.lines());
  }

  /** Goods or a fee that went to another state. */
  static Document.Line toAnotherState(Kind kind, String hsn, int rateBps, int quantity, long value, long taxable) {
    return new Document.Line(kind, hsn, rateBps, quantity, new Amounts(value, taxable, value - taxable, 0, 0));
  }

  /** Goods that stayed in the shop's state, with the odd paisa of the GST in the CGST. */
  static Document.Line inTheState(String hsn, int rateBps, int quantity, long value, long taxable) {
    long tax = value - taxable;
    return new Document.Line(
        Kind.GOODS, hsn, rateBps, quantity, new Amounts(value, taxable, 0, tax - tax / 2, tax / 2));
  }

  /** ₹1,18,000 with 18% inside, to another state. */
  static Document.Line largePhone() {
    return toAnotherState(Kind.GOODS, PHONES, 1800, 1, 1_18_000_00, 1_00_000_00);
  }

  /** ₹999 with 18% inside, to another state. */
  static Document.Line smallPhone() {
    return toAnotherState(Kind.GOODS, PHONES, 1800, 1, 999_00, 846_61);
  }

  /** ₹999 with 18% inside, in the shop's state. */
  static Document.Line smallPhoneAtHome() {
    return inTheState(PHONES, 1800, 1, 999_00, 846_61);
  }

  private static Amounts sum(Document.Line... lines) {
    return Gstr1.sum(List.of(lines).stream().map(Document.Line::amounts).toList());
  }

  private static String yearOf(Instant moment) {
    int begins = FinancialYear.of(moment).begins();
    return "%02d-%02d".formatted(begins % 100, (begins + 1) % 100);
  }
}
