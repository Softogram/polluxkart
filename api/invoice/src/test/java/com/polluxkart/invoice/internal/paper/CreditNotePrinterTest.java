package com.polluxkart.invoice.internal.paper;

import static com.polluxkart.invoice.internal.paper.Papers.KARNATAKA;
import static com.polluxkart.invoice.internal.paper.Papers.UP;
import static com.polluxkart.invoice.internal.paper.Papers.fee;
import static com.polluxkart.invoice.internal.paper.Papers.goods;
import static com.polluxkart.invoice.internal.paper.Papers.phone;
import static com.polluxkart.invoice.internal.paper.Papers.priyaIn;
import static com.polluxkart.invoice.internal.paper.Papers.takingBack;
import static com.polluxkart.invoice.internal.paper.ReadBack.pagesOf;
import static com.polluxkart.invoice.internal.paper.ReadBack.spokenIn;
import static com.polluxkart.invoice.internal.paper.ReadBack.textOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssueInvoice.Buyer;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Payment;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.PrintedInvoice;
import java.io.IOException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * What stands on the PDF of a credit note (#388). The texts are read back out of the PDF, as somebody would copy them.
 * The ids are those of the test plan, docs/design/test/issue-388-credit-note-pdf.md.
 */
class CreditNotePrinterTest {

  /** Rs 1,18,000 with 18% inside, the first example of data-model.md. */
  private static final PrintedInvoice PHONE_IN_UP =
      Papers.of(
          Payment.ONLINE,
          priyaIn(UP),
          goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 9_000_00, 9_000_00, 0));

  private static final PrintedInvoice PHONE_TO_KARNATAKA =
      Papers.of(
          Payment.ONLINE,
          priyaIn(KARNATAKA),
          goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00));

  /** Two rates, a coupon, an odd paisa and both fees, to be paid in cash. */
  private static final PrintedInvoice MIXED =
      Papers.of(
          Payment.CASH_ON_DELIVERY,
          priyaIn(UP),
          goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 10_000_00, 91_525_42, 8_237_29, 8_237_29, 0),
          goods(new Product("Solar lamp", "Philips", "", "9405"), 500, 999_00, 2, 0, 1_902_86, 47_57, 47_57, 0),
          fee(Kind.DELIVERY_FEE, 1800, 49_00, 41_53, 3_74, 3_73),
          fee(Kind.CASH_FEE, 1800, 50_00, 42_37, 3_82, 3_81));

  private final InvoicePrinter printer = new InvoicePrinter();

  /** P1: everything that rule 53(1A) of the CGST Rules lists, and nothing that only an invoice says. */
  @Test
  void aPhoneThatWasReturned() throws IOException {
    assertThat(textOf("credit-note-returned", print(PHONE_IN_UP, CreditNoteReason.RETURNED)))
        .isEqualTo(
            """
            PolluxKart Credit note
            Sold by Credit note number CN/26-27/000012
            Example Traders Credit note date 3 January 2027
            1 Example Road For invoice number PK/26-27/000123
            Example Market Invoice date 25 December 2026
            Lucknow 226001
            Uttar Pradesh (09) Order number PK2612-00042
            GSTIN 09AAAAA0000A1Z0 Place of supply Uttar Pradesh (09)
            Reason Goods returned by the buyer
            Buyer, and address of delivery
            Priya Sharma
            Flat 4B, Lotus Apartments
            Baner Road
            Somewhere 411045
            Uttar Pradesh (09)
            Price with Taxable value
            No. Item Quantity GST (₹) (₹) CGST (₹) SGST (₹) Total (₹)
            1 Galaxy S26 1 PCS 1,18,000.00 1,00,000.00 9,000.00 9,000.00 1,18,000.00
            Samsung, Black, 256 GB 9% 9%
            HSN 85171300
            Total 1,00,000.00 9,000.00 9,000.00 1,18,000.00
            Total of this credit note, GST included For Example Traders
            ₹1,18,000.00
            Rupees one lakh eighteen thousand only
            It takes back the whole of invoice PK/26-27/000123.
            Authorised signatory
            Credit note CN/26-27/000012 Page 1 of 1
            """);
  }

  /** P2: to another state, where the tax is one part, and a parcel that nobody took. */
  @Test
  void aParcelThatCameBackFromAnotherState() throws IOException {
    assertThat(textOf("credit-note-sent-back", print(PHONE_TO_KARNATAKA, CreditNoteReason.SENT_BACK)))
        .contains("Place of supply Karnataka (29)\n", "Reason The parcel came back undelivered\n", "Somewhere 411045\nKarnataka (29)\n")
        .contains("1 Galaxy S26 1 PCS 1,18,000.00 1,00,000.00 18,000.00 1,18,000.00\nSamsung, Black, 256 GB 18%\n")
        .contains("Total 1,00,000.00 18,000.00 1,18,000.00\n")
        .doesNotContain("CGST", "SGST");
  }

  /** P3: the table, the totals and the words are those of the invoice, letter by letter. */
  @Test
  void everyAmountIsTheInvoices() throws IOException {
    String invoice = textOf("two-rates-a-coupon-and-both-fees", printer.print(MIXED));
    String note = textOf("credit-note-two-rates", print(MIXED, CreditNoteReason.SENT_BACK));

    assertThat(amountsIn(note))
        .isEqualTo(amountsIn(invoice))
        .contains("1 Galaxy S26 1 PCS 1,18,000.00 10,000.00 91,525.42 8,237.29 8,237.29 1,08,000.00")
        .contains("3 Delivery fee 49.00 0.00 41.53 3.74 3.73 49.00", "4 Fee for cash on delivery 50.00")
        .contains("Total 10,000.00 93,512.18 8,292.42 8,292.40 1,10,097.00")
        .contains("₹1,10,097.00\nRupees one lakh ten thousand ninety seven only\n");
  }

  /** P4: an order in cash that came back was never paid, so the paper speaks of no money that somebody gets. */
  @ParameterizedTest
  @EnumSource(CreditNoteReason.class)
  void itPromisesNoMoney(CreditNoteReason reason) throws IOException {
    assertThat(String.join("", pagesOf(print(MIXED, reason))))
        .doesNotContainIgnoringCase("refund", "paid", "payment", "payable", "tax invoice", "original for recipient");
  }

  /** P5: more pages than one, and each names the credit note and not the invoice. */
  @Test
  void aLongOneGoesOnOnTheNextPage() throws IOException {
    Line[] lines =
        IntStream.rangeClosed(1, 30)
            .mapToObj(n -> goods(phone("Item %02d".formatted(n)), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00))
            .toArray(Line[]::new);

    List<String> pages =
        pagesOf(
            ReadBack.kept(
                "credit-note-thirty-lines",
                print(Papers.of(Payment.ONLINE, priyaIn(KARNATAKA), lines), CreditNoteReason.RETURNED)));

    assertThat(pages).hasSizeGreaterThan(1);
    for (int page = 1; page <= pages.size(); page++) {
      assertThat(pages.get(page - 1))
          .contains("Credit note CN/26-27/000012 Page " + page + " of " + pages.size())
          .doesNotContain("Invoice PK/26-27/000123 Page");
    }
    assertThat(String.join("", pages)).containsOnlyOnce("Authorised signatory").containsOnlyOnce("₹35,40,000.00");
  }

  /** P6: a name in Hindi is drawn, and read aloud, and what looks like HTML is text. */
  @Test
  void whatPeopleTypedStandsOnItAsTheyTypedIt() throws IOException {
    var buyer = new Buyer("प्रिया शर्मा", "<b>Flat 4B</b>", "[[${note.number}]]", "लखनऊ", UP, "226001");
    byte[] pdf =
        ReadBack.kept(
            "credit-note-in-hindi",
            print(
                Papers.of(Payment.ONLINE, buyer, PHONE_IN_UP.asked().lines().getFirst()), CreditNoteReason.SENT_BACK));

    try (PDDocument document = Loader.loadPDF(pdf)) {
      assertThat(spokenIn(document.getDocumentCatalog().getStructureTreeRoot()))
          .contains("प्रिया शर्मा", "लखनऊ 226001", "Signature", "PolluxKart");
      assertThat(document.getDocumentCatalog().getLanguage()).isEqualTo("en");
      assertThat(document.getDocumentInformation().getTitle()).isEqualTo("Credit note CN/26-27/000012");
    }
    assertThat(String.join("", pagesOf(pdf)))
        .contains("<b>Flat 4B</b>\n[[${note.number}]]\n")
        // The library writes a sign that it lacks as #.
        .doesNotContain("#");
  }

  /** S1: so a second try after a stop makes the same file. It is dated as the credit note, and not as the invoice. */
  @Test
  void theSameCreditNoteGivesTheSameBytes() throws IOException {
    byte[] first = print(PHONE_IN_UP, CreditNoteReason.RETURNED);

    assertThat(new InvoicePrinter().print(takingBack(PHONE_IN_UP, CreditNoteReason.RETURNED))).isEqualTo(first);
    assertThat(print(PHONE_IN_UP, CreditNoteReason.SENT_BACK)).isNotEqualTo(first);
    try (PDDocument document = Loader.loadPDF(first)) {
      assertThat(document.getDocumentInformation().getCreationDate().toInstant())
          .isEqualTo(Papers.TAKEN_BACK.truncatedTo(ChronoUnit.SECONDS));
    }
  }

  /** S2: as for an invoice, a credit note without its signature is not one. */
  @Test
  void aCreditNoteThatLacksAPartIsNeverMade() {
    var broken =
        new PrintedInvoice(
            PHONE_IN_UP.id(),
            PHONE_IN_UP.number(),
            PHONE_IN_UP.issuedAt(),
            PHONE_IN_UP.seller(),
            new byte[] {1, 2, 3},
            PHONE_IN_UP.asked());

    assertThatThrownBy(() -> print(broken, CreditNoteReason.RETURNED))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not whole")
        .hasMessageNotContainingAny("Priya", "Lotus", "base64");
  }

  private byte[] print(PrintedInvoice invoice, CreditNoteReason reason) {
    return printer.print(takingBack(invoice, reason));
  }

  /** From the head of the table to the total in words, without the one line that names the kind of paper. */
  private static String amountsIn(String text) {
    String end = " only\n";
    return text.substring(text.indexOf("No. Item"), text.indexOf(end) + end.length())
        .replaceAll("Total of this (invoice|credit note), GST included", "Total, GST included");
  }
}
