package com.polluxkart.invoice.internal.paper;

import static com.polluxkart.invoice.internal.paper.Papers.KARNATAKA;
import static com.polluxkart.invoice.internal.paper.Papers.UP;
import static com.polluxkart.invoice.internal.paper.Papers.fee;
import static com.polluxkart.invoice.internal.paper.Papers.goods;
import static com.polluxkart.invoice.internal.paper.Papers.phone;
import static com.polluxkart.invoice.internal.paper.Papers.priyaIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.invoice.api.IssueInvoice.Buyer;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssueInvoice.Line;
import com.polluxkart.invoice.api.IssueInvoice.Payment;
import com.polluxkart.invoice.api.IssueInvoice.Product;
import com.polluxkart.invoice.internal.PrintedInvoice;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureNode;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/**
 * What stands on the PDF of an invoice (#156). The texts are read back out of the PDF, as somebody would copy them. The
 * PDFs themselves stay in {@code target/invoices}, for whoever wants to look at them.
 */
class InvoicePrinterTest {

  private static final Path LOOK = Path.of("target/invoices");

  /** Rs 1,18,000 with 18% inside, the first example of data-model.md. */
  private static final Line PHONE_IN_UP =
      goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 9_000_00, 9_000_00, 0);

  private static final Line PHONE_TO_KARNATAKA =
      goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00);

  /** Rs 999 with 18% inside, the second example: an odd paisa. */
  private static final Line CABLE =
      goods(new Product("USB-C cable", "Boat", "", "8544"), 1800, 999_00, 1, 0, 846_61, 76_20, 76_19, 0);

  private final InvoicePrinter printer = new InvoicePrinter();

  /** G1: every field of rule 46, and every amount to the paisa. */
  @Test
  void aPhoneInsideTheState() throws IOException {
    assertThat(textOf("phone-inside-the-state", Papers.of(Payment.ONLINE, priyaIn(UP), PHONE_IN_UP)))
        .isEqualTo(
            """
            PolluxKart Tax invoice
            Original for recipient
            Sold by Invoice number PK/26-27/000123
            Example Traders Invoice date 25 December 2026
            1 Example Road Order number PK2612-00042
            Example Market Order date 21 December 2026
            Lucknow 226001
            Uttar Pradesh (09) Payment Online
            GSTIN 09AAAAA0000A1Z0 Place of supply Uttar Pradesh (09)
            Billed and delivered to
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
            Total of this invoice, GST included For Example Traders
            ₹1,18,000.00
            Rupees one lakh eighteen thousand only
            Tax is not payable on reverse charge.
            Authorised signatory
            Invoice PK/26-27/000123 Page 1 of 1
            """);
  }

  /** G2: the same phone to another state has one tax in place of two. */
  @Test
  void aPhoneToAnotherState() throws IOException {
    assertThat(textOf("phone-to-another-state", Papers.of(Payment.ONLINE, priyaIn(KARNATAKA), PHONE_TO_KARNATAKA)))
        .isEqualTo(
            """
            PolluxKart Tax invoice
            Original for recipient
            Sold by Invoice number PK/26-27/000123
            Example Traders Invoice date 25 December 2026
            1 Example Road Order number PK2612-00042
            Example Market Order date 21 December 2026
            Lucknow 226001
            Uttar Pradesh (09) Payment Online
            GSTIN 09AAAAA0000A1Z0 Place of supply Karnataka (29)
            Billed and delivered to
            Priya Sharma
            Flat 4B, Lotus Apartments
            Baner Road
            Somewhere 411045
            Karnataka (29)
            Price with Taxable value
            No. Item Quantity GST (₹) (₹) IGST (₹) Total (₹)
            1 Galaxy S26 1 PCS 1,18,000.00 1,00,000.00 18,000.00 1,18,000.00
            Samsung, Black, 256 GB 18%
            HSN 85171300
            Total 1,00,000.00 18,000.00 1,18,000.00
            Total of this invoice, GST included For Example Traders
            ₹1,18,000.00
            Rupees one lakh eighteen thousand only
            Tax is not payable on reverse charge.
            Authorised signatory
            Invoice PK/26-27/000123 Page 1 of 1
            """);
  }

  /** G3: the odd paisa of the tax is in CGST, as the order stored it. A product with one version names no choice. */
  @Test
  void aCableWithAnOddPaisa() throws IOException {
    assertThat(textOf("cable-with-an-odd-paisa", Papers.of(Payment.CASH_ON_DELIVERY, priyaIn(UP), CABLE)))
        .contains("Payment Cash on delivery\n")
        .contains(
            """
            1 USB-C cable 1 PCS 999.00 846.61 76.20 76.19 999.00
            Boat 9% 9%
            HSN 8544
            Total 846.61 76.20 76.19 999.00
            """)
        .contains("₹999.00\nRupees nine hundred ninety nine only\n");
  }

  /** G4: two rates, a coupon, and both fees, each as a line without an HSN code and a quantity. */
  @Test
  void twoRatesACouponAndBothFees() throws IOException {
    assertThat(
            textOf(
                "two-rates-a-coupon-and-both-fees",
                Papers.of(
                    Payment.CASH_ON_DELIVERY,
                    priyaIn(UP),
                    goods(phone("Galaxy S26"), 1800, 1_18_000_00, 1, 10_000_00, 91_525_42, 8_237_29, 8_237_29, 0),
                    goods(new Product("Solar lamp", "Philips", "", "9405"), 500, 999_00, 2, 0, 1_902_86, 47_57, 47_57, 0),
                    fee(Kind.DELIVERY_FEE, 1800, 49_00, 41_53, 3_74, 3_73),
                    fee(Kind.CASH_FEE, 1800, 50_00, 42_37, 3_82, 3_81))))
        .contains(
            """
            1 Galaxy S26 1 PCS 1,18,000.00 10,000.00 91,525.42 8,237.29 8,237.29 1,08,000.00
            Samsung, Black, 256 GB 9% 9%
            HSN 85171300
            2 Solar lamp 2 PCS 999.00 0.00 1,902.86 47.57 47.57 1,998.00
            Philips 2.5% 2.5%
            HSN 9405
            3 Delivery fee 49.00 0.00 41.53 3.74 3.73 49.00
            9% 9%
            4 Fee for cash on delivery 50.00 0.00 42.37 3.82 3.81 50.00
            9% 9%
            Total 10,000.00 93,512.18 8,292.42 8,292.40 1,10,097.00
            """)
        .contains("₹1,10,097.00\nRupees one lakh ten thousand ninety seven only\n");
  }

  /** G5: a rate of nothing is a rate too, and a quarter of a percent has all its digits. */
  @Test
  void unusualRates() throws IOException {
    String text =
        textOf(
            "unusual-rates",
            Papers.of(
                Payment.ONLINE,
                priyaIn(UP),
                goods(phone("Free of tax"), 0, 100_00, 1, 0, 100_00, 0, 0, 0),
                goods(phone("A quarter"), 25, 100_00, 1, 0, 99_75, 13, 12, 0)));

    assertThat(text).contains(" 100.00 100.00 0.00 0.00 100.00\nSamsung, Black, 256 GB 0% 0%\n");
    assertThat(text).contains(" 100.00 99.75 0.13 0.12 100.00\nSamsung, Black, 256 GB 0.125% 0.125%\n");
  }

  /** P1: as many pages as it needs, the head of the table on each, and never a line in two halves. */
  @Test
  void aLongInvoiceGoesOnOnTheNextPage() throws IOException {
    Line[] lines =
        IntStream.rangeClosed(1, 20)
            .mapToObj(
                n ->
                    goods(
                        phone("Item %02d with a name so long that it goes on in the next line of its place".formatted(n)),
                        1800, 1_18_000_00, 1, 0, 1_00_000_00, 0, 0, 18_000_00))
            .toArray(Line[]::new);
    byte[] pdf = print("twenty-lines", Papers.of(Payment.ONLINE, priyaIn(KARNATAKA), lines));

    List<String> pages = pagesOf(pdf);
    assertThat(pages).hasSizeGreaterThan(1);
    var seen = new ArrayList<String>();
    for (int page = 1; page <= pages.size(); page++) {
      String text = pages.get(page - 1);
      assertThat(text).contains("Invoice PK/26-27/000123 Page " + page + " of " + pages.size());
      List<String> items = found("Item ([0-9]{2}) with", text);
      if (!items.isEmpty()) {
        assertThat(text).as("the head of the table").contains("No. Item Quantity", "IGST (₹)");
      }
      assertThat(found("(HSN)", text)).as("each line whole on page " + page).hasSameSizeAs(items);
      seen.addAll(items);
    }
    assertThat(seen).containsExactlyElementsOf(IntStream.rangeClosed(1, 20).mapToObj("%02d"::formatted).toList());
    assertThat(String.join("", pages)).containsOnlyOnce("Authorised signatory").containsOnlyOnce("₹23,60,000.00");
    assertThat(String.join("", pages)).containsOnlyOnce("Total 20,00,000.00 3,60,000.00 23,60,000.00");
  }

  /** P2: the largest amounts stand next to each other and never on each other, also with every column. */
  @Test
  void largeAmountsHaveRoom() throws IOException {
    String text =
        textOf(
            "large-amounts",
            Papers.of(
                Payment.ONLINE,
                priyaIn(UP),
                goods(
                    phone("W".repeat(120)),
                    1800, 9999999999L, 9, 1000000000L, 75423728806L, 6788135593L, 6788135592L, 0)));

    assertThat(text)
        .contains("9 PCS 9,99,99,999.99 1,00,00,000.00 75,42,37,288.06 6,78,81,355.93 6,78,81,355.92 88,99,99,999.91")
        .contains("Total 1,00,00,000.00 75,42,37,288.06 6,78,81,355.93 6,78,81,355.92 88,99,99,999.91");
    assertThat(found("(W+)", text).stream().mapToInt(String::length).sum()).isEqualTo(120);
  }

  /** P3: what people typed is only ever text, and nothing is fetched for it. */
  @Test
  void signsOfHtmlArePrintedAsTheyAre() throws IOException {
    var buyer =
        new Buyer(
            "<b>Priya</b> & Sons",
            "<img src=\"https://evil.example/x.png\"/>",
            "</p><style>* { display: none }</style>",
            "\uFFFFSomewhere [[${invoice.number}]]",
            UP,
            "226001");
    String text =
        textOf(
            "signs-of-html",
            Papers.of(
                Payment.ONLINE,
                buyer,
                goods(
                    new Product("Case <script>alert(1)</script>", "A&B", "5\" < 6\"", "8517"),
                    1800, 1_18_000_00, 1, 0, 1_00_000_00, 9_000_00, 9_000_00, 0)));

    assertThat(text)
        .contains(
            """
            <b>Priya</b> & Sons
            <img src="https://evil.example/x.png"/>
            </p><style>* { display: none }</style>
            Somewhere [[${invoice.number}]] 226001
            """)
        .contains("Case <script>alert(1)</script>", "A&B, 5\" < 6\"");
  }

  /** P4: a name in Hindi is a picture, and whoever has the PDF read aloud still hears the name. */
  @Test
  void aNameInHindiCanBeReadAloud() throws IOException {
    var buyer = new Buyer("प्रिया शर्मा", "Flat 4B, कृष्णा अपार्टमेंट", "Baner Road", "लखनऊ", UP, "226001");
    byte[] pdf = print("name-in-hindi", Papers.of(Payment.ONLINE, buyer, PHONE_IN_UP));

    try (PDDocument document = Loader.loadPDF(pdf)) {
      assertThat(spokenIn(document.getDocumentCatalog().getStructureTreeRoot()))
          .contains("प्रिया शर्मा", "Flat 4B, कृष्णा अपार्टमेंट", "लखनऊ 226001", "Signature", "PolluxKart");
      assertThat(document.getDocumentCatalog().getLanguage()).isEqualTo("en");
      assertThat(document.getDocumentInformation().getTitle()).isEqualTo("Invoice PK/26-27/000123");
    }
    // The library writes a sign that it lacks as #.
    assertThat(textOf("name-in-hindi", Papers.of(Payment.ONLINE, buyer, PHONE_IN_UP)))
        .contains("Baner Road\nUttar Pradesh (09)\n")
        .doesNotContain("#");
  }

  /** P5: a reader without our fonts shows every letter, the rupee sign too. The paper is A4. */
  @Test
  void itCarriesItsFonts() throws IOException {
    try (PDDocument document = Loader.loadPDF(printer.print(Papers.of(Payment.ONLINE, priyaIn(UP), PHONE_IN_UP)))) {
      PDPage page = document.getPage(0);
      var fonts = new ArrayList<String>();
      for (COSName name : page.getResources().getFontNames()) {
        PDFont font = page.getResources().getFont(name);
        assertThat(font.isEmbedded()).as(font.getName()).isTrue();
        fonts.add(font.getName().replaceFirst("^[A-Z]{6}\\+", ""));
      }
      assertThat(fonts).containsExactlyInAnyOrder("Inter-Regular", "Inter-SemiBold", "SpaceGrotesk-Bold");
      assertThat(page.getMediaBox().getWidth()).isBetween(595f, 596f);
      assertThat(page.getMediaBox().getHeight()).isBetween(841f, 842f);
      assertThat(page.getAnnotations()).as("links").isEmpty();
    }
  }

  /** S1: so a second try after a stop makes the same file, and never a second one. */
  @Test
  void theSameInvoiceGivesTheSameBytes() throws IOException {
    var hindi = new Buyer("प्रिया शर्मा", "Flat 4B", null, "लखनऊ", UP, "226001");
    PrintedInvoice invoice = Papers.of(Payment.ONLINE, hindi, PHONE_IN_UP);
    byte[] first = printer.print(invoice);

    assertThat(new InvoicePrinter().print(invoice)).isEqualTo(first);
    assertThat(printer.print(Papers.of(Payment.CASH_ON_DELIVERY, hindi, PHONE_IN_UP))).isNotEqualTo(first);
    try (PDDocument document = Loader.loadPDF(first)) {
      assertThat(document.getDocumentInformation().getCreationDate().toInstant())
          .isEqualTo(Papers.ISSUED.truncatedTo(ChronoUnit.SECONDS));
    }
  }

  /** S2: the library only warns about a picture that it cannot read, and an invoice without its signature is not one. */
  @Test
  void anInvoiceThatLacksAPartIsNeverMade() {
    PrintedInvoice whole = Papers.of(Payment.ONLINE, priyaIn(UP), PHONE_IN_UP);
    var broken =
        new PrintedInvoice(
            whole.id(), whole.number(), whole.issuedAt(), whole.seller(), new byte[] {1, 2, 3}, whole.asked());

    assertThatThrownBy(() -> printer.print(broken))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not whole")
        .hasMessageNotContainingAny("Priya", "Lotus", "base64");
  }

  /** L1: the colours are those of the theme, and no value has a way into the page as anything but text. */
  @Test
  void theTemplateFollowsTheTheme() throws IOException {
    String template = Files.readString(Path.of("src/main/resources/invoice/invoice.html"));

    assertThat(found("(#[0-9a-f]{6})", template)).isNotEmpty().isSubsetOf("#1f292e", "#265954", "#dae7e5");
    for (String file : List.of("invoice.html", "typed.html")) {
      assertThat(Files.readString(Path.of("src/main/resources/invoice", file)))
          .doesNotContain("th:utext", "[(", "[[", "http://www.example", "\u2014");
    }
  }

  private byte[] print(String name, PrintedInvoice invoice) throws IOException {
    byte[] pdf = printer.print(invoice);
    Files.write(Files.createDirectories(LOOK).resolve(name + ".pdf"), pdf);
    return pdf;
  }

  private String textOf(String name, PrintedInvoice invoice) throws IOException {
    return String.join("", pagesOf(print(name, invoice)));
  }

  /** The text of each page, line by line from the top, as it stands next to each other. */
  private static List<String> pagesOf(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      var pages = new ArrayList<String>();
      for (int page = 1; page <= document.getNumberOfPages(); page++) {
        var reader = new PDFTextStripper();
        reader.setSortByPosition(true);
        reader.setStartPage(page);
        reader.setEndPage(page);
        pages.add(reader.getText(document).replaceAll("[ \t]+\n", "\n").strip() + "\n");
      }
      return pages;
    }
  }

  private static List<String> found(String pattern, String text) {
    return Pattern.compile(pattern).matcher(text).results().map(match -> match.group(1)).toList();
  }

  /** What stands in the PDF for each picture. */
  private static List<String> spokenIn(PDStructureNode node) {
    var spoken = new ArrayList<String>();
    for (Object child : node.getKids()) {
      if (child instanceof PDStructureElement element) {
        if (element.getAlternateDescription() != null) {
          spoken.add(element.getAlternateDescription());
        }
        spoken.addAll(spokenIn(element));
      }
    }
    return spoken;
  }
}
