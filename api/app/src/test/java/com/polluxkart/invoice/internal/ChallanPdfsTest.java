package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.KARNATAKA;
import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.atOnce;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfChallans;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.SeenInvoices.STORE_IS_DOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.Photo;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.internal.persistence.ChallanPdfBook;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

/**
 * One PDF for each delivery challan, made after it was issued and then never again, beside those of the invoice and of
 * any credit note (#434). The ids are those of the test plan, docs/design/test/issue-434-delivery-challan.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class ChallanPdfsTest {

  /** Where the tests keep them, as their application.yml says. */
  private static final Path STORE = Path.of(System.getProperty("java.io.tmpdir"), "polluxkart-test-invoices");

  /** One for all tests here, because none of them asks for a certain number. */
  private static final FinancialYear YEAR = ownYearOfChallans();

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;
  @Autowired private FailedEventPublications failed;

  private Invoicing invoicing;

  @BeforeEach
  void aShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
  }

  @AfterEach
  void asANewShopHasThem() {
    STORE_IS_DOWN.set(false);
    invoicing.asANewShopHasThem();
  }

  /** M1: nobody has to ask for it. The file, its row and what is handed out are one and the same. */
  @Test
  void anIssuedChallanGetsItsPdf(CapturedOutput output) throws IOException {
    IssuedChallan challan = sendAgain(invoicing.invoiced());

    await().until(() -> sha256Of(challan.order()) != null);

    String sha256 = sha256Of(challan.order());
    byte[] stored = Files.readAllBytes(STORE.resolve(sha256 + ".pdf"));
    assertThat(sha256(stored)).isEqualTo(sha256);
    InvoicePdf handedOut = invoice.challanPdfOf(challan.order());
    assertThat(fileIn(handedOut)).isEqualTo(stored);
    assertThat(handedOut.fileName())
        .isEqualTo("delivery-challan-" + challan.number().replace('/', '-') + ".pdf")
        .startsWith("delivery-challan-DC-");
    assertThat(shop.getBean(InvoicePdfs.class).numbered(challan.number()).pdf()).as("by its number").isEqualTo(stored);
    assertThat(textOf(stored))
        .contains("Delivery challan", challan.number(), challan.invoice(), "Free replacement, no supply")
        .contains("Example Traders", "Priya Sharma", "1,00,000.00");
    assertThat(Logs.withEvent(output, "challan_pdf_stored"))
        .filteredOn(line -> line.path("challan").asString("").equals(challan.number()))
        .hasSize(1);
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments", "Example Traders");
  }

  /** M2: whoever comes first makes it, also when many ask at once and beside the event. */
  @Test
  void manyAtOnceGetOneAndTheSame() throws InterruptedException {
    IssuedChallan challan = sendAgain(invoicing.invoiced());
    Callable<InvoicePdf> ask = () -> invoice.challanPdfOf(challan.order());

    List<Object> answers = atOnce(Collections.nCopies(8, ask));

    assertThat(answers).hasOnlyElementsOfType(InvoicePdf.class);
    assertThat(answers).as("eight times the same file").hasSize(8).containsOnly(answers.getFirst());
    awaitThePdfOf(challan.order());
    assertThat(sha256Of(challan.order())).isEqualTo(sha256(fileIn((InvoicePdf) answers.getFirst())));
  }

  /** M3: the goods leave while the store does not answer, and the PDF comes when the event is tried again. */
  @Test
  void theStoreMayBeDownWhenAChallanIsIssued() {
    OrderId order = invoicing.invoiced();
    // The PDF of the invoice is not what fails below.
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(order)));
    STORE_IS_DOWN.set(true);
    IssuedChallan challan = sendAgain(order);
    await().until(() -> "FAILED".equals(invoicing.challanPdfEventOf(order)));

    assertThat(invoice.challansOf(List.of(order))).as("the challan stands").containsExactly(challan);
    assertThat(sha256Of(order)).as("no row without its file").isNull();
    refuses(order, InvoiceErrorCode.CHALLAN_UNAVAILABLE);

    STORE_IS_DOWN.set(false);
    // As the job event_retry hands it to its listener again.
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            // It takes the oldest ones first and filters after that, and other tests leave many behind.
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(event -> event.getEvent().toString().contains(order.value().toString())));
    awaitThePdfOf(order);
    assertThat(sha256Of(order)).isNotNull();
    assertThat(invoice.challanPdfOf(order).base64()).isNotEmpty();
  }

  /** M4: also when the event gave up, the first download makes the PDF. It shows the consigner of the challan's moment. */
  @Test
  void aLatePdfIsMadeByTheDownloadAndShowsTheShopAsItWas() throws IOException {
    OrderId order = invoicing.invoiced();
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(order)));
    STORE_IS_DOWN.set(true);
    sendAgain(order);
    await().until(() -> "FAILED".equals(invoicing.challanPdfEventOf(order)));
    invoicing.complete(inBengaluru("PK"));
    STORE_IS_DOWN.set(false);

    InvoicePdf first = invoice.challanPdfOf(order);

    assertThat(textOf(fileIn(first)))
        .contains("1 Example Road", "Lucknow 226001", "GSTIN 09AAAAA0000A1Z0")
        .doesNotContain("Bengaluru", "29AAAAA0000A1ZY", "Sample Street");
    assertThat(sha256Of(order)).isEqualTo(sha256(fileIn(first)));
    assertThat(invoice.challanPdfOf(order)).isEqualTo(first);
  }

  /** M5: somebody has changed the file. It is not handed out, no other one takes its place, and the invoice's still is. */
  @Test
  void aChangedFileIsNeverHandedOut(CapturedOutput output) throws IOException {
    IssuedChallan challan = sendAgain(invoicing.invoiced());
    // The event's own run may still be on its way, and would put the first file back.
    awaitThePdfOf(challan.order());
    String sha256 = sha256Of(challan.order());
    Path file = STORE.resolve(sha256 + ".pdf");
    byte[] changed = Files.readAllBytes(file);
    changed[changed.length / 2]++;
    Files.write(file, changed);

    refuses(challan.order(), InvoiceErrorCode.CHALLAN_UNAVAILABLE);

    assertThat(Files.readAllBytes(file)).as("left as it is, for whoever looks into it").isEqualTo(changed);
    assertThat(sha256Of(challan.order())).isEqualTo(sha256);
    assertThat(Logs.withEvent(output, "challan_pdf_changed"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("challan").asString("")).isEqualTo(challan.number()));
    assertThat(invoice.pdfOf(challan.order()).base64()).isNotEmpty();
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments");
  }

  /** M6: the store lost it. */
  @Test
  void aMissingFileIsNotMadeAnew() throws IOException {
    IssuedChallan challan = sendAgain(invoicing.invoiced());
    // As above.
    awaitThePdfOf(challan.order());
    InvoicePdf before = invoice.challanPdfOf(challan.order());
    Path file = STORE.resolve(sha256Of(challan.order()) + ".pdf");
    byte[] kept = Files.readAllBytes(file);
    Files.delete(file);

    refuses(challan.order(), InvoiceErrorCode.CHALLAN_UNAVAILABLE);
    assertThat(file).doesNotExist();

    Files.write(file, kept);
    assertThat(invoice.challanPdfOf(challan.order())).isEqualTo(before);
  }

  /** M7: the PDFs of the invoice and of a credit note of another order are other files, and stay what they were. */
  @Test
  void theOtherPapersStayAsTheyAre() {
    OrderId order = invoicing.invoiced();
    OrderId takenBack = invoicing.invoiced();
    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(takenBack, CreditNoteReason.RETURNED);
    InvoicePdf invoicePdf = invoice.pdfOf(order);
    InvoicePdf creditNotePdf = invoice.creditNotePdfOf(takenBack);
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(order)));
    await().until(() -> "COMPLETED".equals(invoicing.creditNotePdfEventOf(takenBack)));
    String row = invoiceRowOf(order);

    sendAgain(order);
    awaitThePdfOf(order);
    InvoicePdf challan = invoice.challanPdfOf(order);

    assertThat(invoice.pdfOf(order)).isEqualTo(invoicePdf);
    assertThat(invoiceRowOf(order)).isEqualTo(row);
    assertThat(invoice.creditNotePdfOf(takenBack)).isEqualTo(creditNotePdf);
    assertThat(challan.fileName()).isNotEqualTo(invoicePdf.fileName());
    assertThat(sha256(fileIn(challan))).isEqualTo(sha256Of(order)).isNotEqualTo(sha256(fileIn(invoicePdf)));
  }

  /** M8: an order whose goods were not sent again, one that was not shipped, and a number that no challan has. */
  @Test
  void anOrderWithoutAChallanHasNoPdf() {
    refuses(invoicing.invoiced(), InvoiceErrorCode.CHALLAN_NOT_FOUND);
    refuses(new OrderId(UUID.randomUUID()), InvoiceErrorCode.CHALLAN_NOT_FOUND);
    assertThatThrownBy(() -> shop.getBean(InvoicePdfs.class).numbered("DC/" + YEAR.inShort() + "/999999"))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.CHALLAN_NOT_FOUND));
  }

  /**
   * M9: what the PDF is drawn from, field by field: the consigner and the signature of the challan's own moment, only the
   * goods of the invoice, and the buyer, the place and the number of the invoice.
   */
  @Test
  void theChallanIsReadBackAsItWasIssued() {
    IssueInvoice asked =
        asked(
            UP,
            KARNATAKA,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 0, 0, 35_847_46),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 0, 0, 47_57),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 0, 0, 7_32),
            fee(Kind.CASH_FEE, 500, 1_00, 95, 0, 0, 5));
    IssuedInvoice issued = invoicing.at(dayOf(LONG_AGO, 1)).issue(asked);
    invoicing.complete(inBengaluru("PK"));
    TaxSettingsAdmin admin = invoicing.settingsAt(Instant.parse("2001-06-02T00:00:00Z"));
    admin.changeSignature(new UserId(UUID.randomUUID()), admin.read().signature().version(), Photo.jpeg(420, 210));
    byte[] signature = database.queryForObject("SELECT picture FROM invoice.store_signature", byte[].class);
    IssuedChallan challan = sendAgain(asked.order());
    // The shop changes again after the goods left.
    invoicing.complete(inLucknow("PK"));

    UUID id = invoicing.challanOf(asked.order());
    PrintedChallan printed = shop.getBean(ChallanPdfBook.class).printed(id);

    assertThat(printed.id()).isEqualTo(id);
    assertThat(printed.number()).isEqualTo(challan.number());
    assertThat(printed.issuedAt()).isEqualTo(dayOf(YEAR, 7));
    assertThat(printed.shop()).isEqualTo(KARNATAKA);
    assertThat(printed.seller())
        .as("the shop in Bengaluru, with the prefix of the number")
        .isEqualTo(
            new TaxSettings.Details(
                "Example Traders South",
                TaxSettingsPage.GSTIN_OF_KARNATAKA,
                "2 Sample Street",
                null,
                "Bengaluru",
                "560001",
                "DC"));
    assertThat(printed.signature()).isEqualTo(signature);
    assertThat(printed.invoice()).isEqualTo(issued.number());
    assertThat(printed.invoiceIssuedAt()).isEqualTo(dayOf(LONG_AGO, 1));
    assertThat(printed.orderNumber()).isEqualTo(asked.orderNumber());
    assertThat(printed.buyer()).isEqualTo(asked.buyer());
    assertThat(printed.placeOfSupply()).isEqualTo(KARNATAKA);
    assertThat(printed.lines())
        .containsExactly(
            new PrintedChallan.Goods(1, asked.lines().get(0).product(), 2, new Money(1_99_152_54)),
            new PrintedChallan.Goods(2, asked.lines().get(1).product(), 1, new Money(951_43)));
    assertThat(printed.value()).isEqualTo(new Money(2_00_103_97)).isEqualTo(challan.value());
  }

  private IssuedChallan sendAgain(OrderId order) {
    return invoicing.challansAt(dayOf(YEAR, 7)).issue(order);
  }

  private void awaitThePdfOf(OrderId order) {
    await().until(() -> "COMPLETED".equals(invoicing.challanPdfEventOf(order)));
  }

  private void refuses(OrderId order, InvoiceErrorCode code) {
    assertThatThrownBy(() -> invoice.challanPdfOf(order))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code))
        .hasMessageNotContainingAny("Priya", "Lotus");
  }

  /** Null while the challan has no PDF. */
  private String sha256Of(OrderId order) {
    return database.queryForObject(
        """
        SELECT max(p.sha256)
          FROM invoice.challan_pdfs p JOIN invoice.challans challan ON challan.id = p.challan_id
               JOIN invoice.invoices i ON i.id = challan.invoice_id
         WHERE i.order_id = ?
        """,
        String.class,
        order.value());
  }

  private String invoiceRowOf(OrderId order) {
    return database.queryForObject(
        "SELECT to_jsonb(pdf)::text FROM invoice.invoice_pdfs pdf WHERE invoice_id = ?",
        String.class,
        invoicing.invoiceOf(order));
  }

  private static byte[] fileIn(InvoicePdf pdf) {
    return Base64.getDecoder().decode(pdf.base64());
  }

  private static String textOf(byte[] pdf) throws IOException {
    try (var document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }

  private static String sha256(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }
}
