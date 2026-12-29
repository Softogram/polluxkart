package com.polluxkart.invoice.internal.paper;

import static com.polluxkart.invoice.internal.paper.Papers.KARNATAKA;
import static com.polluxkart.invoice.internal.paper.Papers.UP;
import static com.polluxkart.invoice.internal.paper.Papers.fee;
import static com.polluxkart.invoice.internal.paper.Papers.goods;
import static com.polluxkart.invoice.internal.paper.Papers.phone;
import static com.polluxkart.invoice.internal.paper.Papers.priyaIn;
import static com.polluxkart.invoice.internal.paper.Papers.sentAgain;
import static com.polluxkart.invoice.internal.paper.ReadBack.pagesOf;
import static com.polluxkart.invoice.internal.paper.ReadBack.spokenIn;
import static com.polluxkart.invoice.internal.paper.ReadBack.textOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.invoice.api.IssueInvoice.Buyer;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Payment;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.PrintedChallan;
import com.polluxkart.invoice.internal.PrintedInvoice;
import java.io.IOException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

/**
 * What stands on the PDF of a delivery challan (#434): what Rule 55 of the CGST Rules lists for goods that travel
 * without a sale. The texts are read back out of the PDF, as somebody would copy them. The ids are those of the test
 * plan, docs/design/test/issue-434-delivery-challan.md.
 */
class ChallanPrinterTest {

  /** Two rates, a coupon, an odd paisa and both fees, paid in cash: the invoice whose goods are sent again. */
  private static final PrintedInvoice MIXED =
      Papers.of(
          Payment.CASH_ON_DELIVERY,
          priyaIn(UP),
          goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 10_000_00, 91_525_42, 8_237_29, 8_237_29, 0),
          goods(new Product("Solar lamp", "Philips", "", "9405"), 500, 999_00, 2, 0, 1_902_86, 47_57, 47_57, 0),
          fee(Kind.DELIVERY_FEE, 1800, 49_00, 41_53, 3_74, 3_73),
          fee(Kind.CASH_FEE, 1800, 50_00, 42_37, 3_82, 3_81));

  private static final PrintedInvoice PHONE_TO_KARNATAKA =
      Papers.of(
          Payment.ONLINE,
          priyaIn(KARNATAKA),
          goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00));

  private final InvoicePrinter printer = new InvoicePrinter();

  /** P1: everything that Rule 55(1) lists, the first invoice and the reason, and no tax. The fees do not travel. */
  @Test
  void aPhoneAndALampSentAgainInsideTheState() throws IOException {
    assertThat(textOf("challan-inside-the-state", printer.print(sentAgain(MIXED))))
        .isEqualTo(
            """
            PolluxKart Delivery challan
            Consigner Challan number DC/26-27/000001
            Example Traders Challan date 10 January 2027
            1 Example Road For invoice number PK/26-27/000123
            Example Market Invoice date 25 December 2026
            Lucknow 226001
            Uttar Pradesh (09) Order number PK2612-00042
            GSTIN 09AAAAA0000A1Z0 Place of supply Uttar Pradesh (09)
            Reason Free replacement, no supply
            Consignee, and address of delivery
            Priya Sharma
            Flat 4B, Lotus Apartments
            Baner Road
            Somewhere 411045
            Uttar Pradesh (09)
            Taxable
            No. Item Quantity value (₹)
            1 Galaxy S26 1 PCS 91,525.42
            Samsung, Black, 256 GB
            HSN 85171300
            2 Solar lamp 2 PCS 1,902.86
            Philips
            HSN 9405
            Total 93,428.28
            Value of the goods, with no GST For Example Traders
            ₹93,428.28
            Rupees ninety three thousand four hundred twenty eight and twenty eight paise only
            Free replacement for invoice PK/26-27/000123: no supply, so no GST is charged.
            Authorised signatory
            Delivery challan DC/26-27/000001 Page 1 of 1
            """);
  }

  /** P2: to another state, the state of delivery is the place of supply, and still no GST is charged. */
  @Test
  void toAnotherState() throws IOException {
    assertThat(textOf("challan-to-another-state", printer.print(sentAgain(PHONE_TO_KARNATAKA))))
        .contains("Place of supply Karnataka (29)\n", "Somewhere 411045\nKarnataka (29)\n")
        .contains("1 Galaxy S26 1 PCS 1,00,000.00\n", "Total 1,00,000.00\n", "₹1,00,000.00\n")
        .doesNotContain("CGST", "SGST", "IGST", "18%", "1,18,000.00");
  }

  /** P3: more pages than one, and each names the challan. */
  @Test
  void aLongOneGoesOnOnTheNextPage() throws IOException {
    Line[] lines =
        IntStream.rangeClosed(1, 30)
            .mapToObj(n -> goods(phone("Item %02d".formatted(n)), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00))
            .toArray(Line[]::new);

    List<String> pages =
        pagesOf(
            ReadBack.kept(
                "challan-thirty-lines", printer.print(sentAgain(Papers.of(Payment.ONLINE, priyaIn(KARNATAKA), lines)))));

    assertThat(pages).hasSizeGreaterThan(1);
    for (int page = 1; page <= pages.size(); page++) {
      assertThat(pages.get(page - 1))
          .contains("Delivery challan DC/26-27/000001 Page " + page + " of " + pages.size())
          .doesNotContain("Invoice PK/26-27/000123 Page");
    }
    assertThat(String.join("", pages))
        .containsOnlyOnce("Authorised signatory")
        .containsOnlyOnce("₹30,00,000.00")
        .contains("30 Item 30 1 PCS 1,00,000.00\n");
  }

  /** P4: a name in Hindi is drawn, and read aloud, and what looks like HTML is text. */
  @Test
  void whatPeopleTypedStandsOnItAsTheyTypedIt() throws IOException {
    var buyer = new Buyer("प्रिया शर्मा", "<b>Flat 4B</b>", "[[${challan.number}]]", "लखनऊ", UP, "226001");
    var product = new Product("<i>Lamp</i> ${shop}", "Philips", "[(${logo})]", "9405");
    byte[] pdf =
        ReadBack.kept(
            "challan-in-hindi",
            printer.print(
                sentAgain(
                    Papers.of(
                        Payment.ONLINE, buyer, goods(product, 500, 999_00, 1, 0, 951_43, 23_79, 23_78, 0)))));

    try (PDDocument document = Loader.loadPDF(pdf)) {
      assertThat(spokenIn(document.getDocumentCatalog().getStructureTreeRoot()))
          .contains("प्रिया शर्मा", "लखनऊ 226001", "Signature", "PolluxKart");
      assertThat(document.getDocumentCatalog().getLanguage()).isEqualTo("en");
      assertThat(document.getDocumentInformation().getTitle()).isEqualTo("Delivery challan DC/26-27/000001");
    }
    assertThat(String.join("", pagesOf(pdf)))
        .contains("<b>Flat 4B</b>\n[[${challan.number}]]\n", "<i>Lamp</i> ${shop}", "[(${logo})]")
        // The library writes a sign that it lacks as #.
        .doesNotContain("#");
  }

  /** P5: it is no invoice and no credit note, sells nothing and asks for no money. */
  @Test
  void itSaysNothingThatOnlyASaleSays() throws IOException {
    assertThat(String.join("", pagesOf(printer.print(sentAgain(MIXED)))))
        .doesNotContainIgnoringCase(
            "tax invoice", "original for", "credit note", "sold by", "payment", "paid", "payable", "refund",
            "cash on delivery", "delivery fee", "CGST", "SGST", "IGST", "GST included", "9%")
        .contains("so no GST is charged.", "Free replacement, no supply");
  }

  /** S1: so a second try after a stop makes the same file. It is dated as the challan, and not as the invoice. */
  @Test
  void theSameChallanGivesTheSameBytes() throws IOException {
    byte[] first = printer.print(sentAgain(MIXED));

    assertThat(new InvoicePrinter().print(sentAgain(MIXED))).isEqualTo(first);
    assertThat(printer.print(sentAgain(PHONE_TO_KARNATAKA))).isNotEqualTo(first);
    try (PDDocument document = Loader.loadPDF(first)) {
      assertThat(document.getDocumentInformation().getCreationDate().toInstant())
          .isEqualTo(Papers.SENT_AGAIN.truncatedTo(ChronoUnit.SECONDS));
    }
  }

  /** S2: as for an invoice, a challan without its signature is not one. */
  @Test
  void aChallanThatLacksAPartIsNeverMade() {
    PrintedChallan whole = sentAgain(MIXED);
    var broken =
        new PrintedChallan(
            whole.id(),
            whole.number(),
            whole.issuedAt(),
            whole.shop(),
            whole.seller(),
            new byte[] {1, 2, 3},
            whole.invoice(),
            whole.invoiceIssuedAt(),
            whole.orderNumber(),
            whole.buyer(),
            whole.placeOfSupply(),
            whole.lines(),
            whole.value());

    assertThatThrownBy(() -> printer.print(broken))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not whole")
        .hasMessageNotContainingAny("Priya", "Lotus", "base64");
  }
}
