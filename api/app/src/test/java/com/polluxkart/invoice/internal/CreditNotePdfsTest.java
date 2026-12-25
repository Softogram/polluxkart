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
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.SeenInvoices.STORE_IS_DOWN;
import static com.polluxkart.invoice.internal.SeenInvoices.STORE_IS_SLOW;
import static com.polluxkart.invoice.internal.SeenInvoices.WAITING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.internal.persistence.CreditNotePdfBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

/**
 * One PDF for each credit note, made after it was issued and then never again, beside the one of its invoice (#388).
 * The ids are those of the test plan, docs/design/test/issue-388-credit-note-pdf.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class CreditNotePdfsTest {

  /** Where the tests keep them, as their application.yml says. */
  private static final Path STORE = Path.of(System.getProperty("java.io.tmpdir"), "polluxkart-test-invoices");

  /** One for all tests here, because none of them asks for a certain number. */
  private static final FinancialYear YEAR = ownYearOfCreditNotes();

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
  void anIssuedCreditNoteGetsItsPdf(CapturedOutput output) throws IOException {
    IssuedCreditNote note = takeBack(invoicing.invoiced());

    await().until(() -> sha256Of(note.order()) != null);

    String sha256 = sha256Of(note.order());
    byte[] stored = Files.readAllBytes(STORE.resolve(sha256 + ".pdf"));
    assertThat(sha256(stored)).isEqualTo(sha256);
    InvoicePdf handedOut = invoice.creditNotePdfOf(note.order());
    assertThat(fileIn(handedOut)).isEqualTo(stored);
    assertThat(handedOut.fileName()).isEqualTo("credit-note-" + note.number().replace('/', '-') + ".pdf");
    assertThat(textOf(stored))
        .contains("Credit note", note.number(), note.invoice(), "The parcel came back undelivered")
        .contains("Example Traders", "Priya Sharma", "1,18,000.00");
    assertThat(Logs.withEvent(output, "credit_note_pdf_stored"))
        .filteredOn(line -> line.path("creditNote").asString("").equals(note.number()))
        .hasSize(1);
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments", "Example Traders");
  }

  /** M2: whoever comes first makes it, also when many ask at once and beside the event. */
  @Test
  void manyAtOnceGetOneAndTheSame() throws InterruptedException {
    IssuedCreditNote note = takeBack(invoicing.invoiced());
    Callable<InvoicePdf> ask = () -> invoice.creditNotePdfOf(note.order());

    List<Object> answers = atOnce(Collections.nCopies(8, ask));

    assertThat(answers).hasOnlyElementsOfType(InvoicePdf.class);
    assertThat(answers).as("eight times the same file").hasSize(8).containsOnly(answers.getFirst());
    awaitThePdfOf(note.order());
    assertThat(sha256Of(note.order())).isEqualTo(sha256(fileIn((InvoicePdf) answers.getFirst())));
  }

  /** M3: an invoice is taken back while the store does not answer, and the PDF comes when the event is tried again. */
  @Test
  void theStoreMayBeDownWhenACreditNoteIsIssued() {
    OrderId order = invoicing.invoiced();
    STORE_IS_DOWN.set(true);
    IssuedCreditNote note = takeBack(order);
    await().until(() -> "FAILED".equals(invoicing.creditNotePdfEventOf(order)));

    assertThat(invoice.creditNotesOf(List.of(order))).as("the credit note stands").containsExactly(note);
    assertThat(sha256Of(order)).as("no row without its file").isNull();
    refuses(order, InvoiceErrorCode.CREDIT_NOTE_UNAVAILABLE);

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
    assertThat(invoice.creditNotePdfOf(order).base64()).isNotEmpty();
  }

  /** M4: also when the event gave up, the first download makes the PDF. It shows the shop as it was, wherever it is now. */
  @Test
  void aLatePdfIsMadeByTheDownloadAndShowsTheShopAsItWas() throws IOException {
    OrderId order = invoicing.invoiced();
    STORE_IS_DOWN.set(true);
    takeBack(order);
    await().until(() -> "FAILED".equals(invoicing.creditNotePdfEventOf(order)));
    invoicing.complete(inBengaluru("PK"));
    STORE_IS_DOWN.set(false);

    InvoicePdf first = invoice.creditNotePdfOf(order);

    assertThat(textOf(fileIn(first)))
        .contains("1 Example Road", "Lucknow 226001", "GSTIN 09AAAAA0000A1Z0")
        .doesNotContain("Bengaluru", "29AAAAA0000A1ZY", "Sample Street");
    assertThat(sha256Of(order)).isEqualTo(sha256(fileIn(first)));
    assertThat(invoice.creditNotePdfOf(order)).isEqualTo(first);
  }

  /** M5: more PDFs than the shop has connections wait for a slow store, and the shop goes on meanwhile. */
  @Test
  void aSlowStoreKeepsNoConnectionOfTheDatabase() throws SQLException {
    HikariDataSource connections = shop.getBean(DataSource.class).unwrap(HikariDataSource.class);
    int many = connections.getMaximumPoolSize() + 2;
    List<OrderId> orders = Stream.generate(invoicing::invoiced).limit(many).toList();
    // The PDFs of their invoices are not what waits below.
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> orders.stream().allMatch(each -> "COMPLETED".equals(invoicing.pdfEventOf(each))));
    var slow = new CountDownLatch(1);
    STORE_IS_SLOW.set(slow);
    try {
      orders.forEach(this::takeBack);

      await().atMost(Duration.ofSeconds(20)).until(() -> WAITING.get() == many);

      assertThat(connections.getHikariPoolMXBean().getActiveConnections()).as("in use while all wait").isZero();
      slow.countDown();
      await()
          .atMost(Duration.ofSeconds(20))
          .until(() -> orders.stream().allMatch(each -> "COMPLETED".equals(invoicing.creditNotePdfEventOf(each))));
    } finally {
      STORE_IS_SLOW.set(null);
      slow.countDown();
    }
  }

  /** M6: somebody has changed the file. It is not handed out, no other one takes its place, and the invoice is as before. */
  @Test
  void aChangedFileIsNeverHandedOut(CapturedOutput output) throws IOException {
    IssuedCreditNote note = takeBack(invoicing.invoiced());
    // The event's own run may still be on its way, and would put the first file back.
    awaitThePdfOf(note.order());
    String sha256 = sha256Of(note.order());
    Path file = STORE.resolve(sha256 + ".pdf");
    byte[] changed = Files.readAllBytes(file);
    changed[changed.length / 2]++;
    Files.write(file, changed);

    refuses(note.order(), InvoiceErrorCode.CREDIT_NOTE_UNAVAILABLE);

    assertThat(Files.readAllBytes(file)).as("left as it is, for whoever looks into it").isEqualTo(changed);
    assertThat(sha256Of(note.order())).isEqualTo(sha256);
    assertThat(Logs.withEvent(output, "credit_note_pdf_changed"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("creditNote").asString("")).isEqualTo(note.number()));
    assertThat(invoice.pdfOf(note.order()).base64()).isNotEmpty();
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments");
  }

  /** M7: the store lost it. */
  @Test
  void aMissingFileIsNotMadeAnew() throws IOException {
    IssuedCreditNote note = takeBack(invoicing.invoiced());
    // As above.
    awaitThePdfOf(note.order());
    InvoicePdf before = invoice.creditNotePdfOf(note.order());
    Path file = STORE.resolve(sha256Of(note.order()) + ".pdf");
    byte[] kept = Files.readAllBytes(file);
    Files.delete(file);

    refuses(note.order(), InvoiceErrorCode.CREDIT_NOTE_UNAVAILABLE);
    assertThat(file).doesNotExist();

    Files.write(file, kept);
    assertThat(invoice.creditNotePdfOf(note.order())).isEqualTo(before);
  }

  /** M8: the PDF of the invoice is another file, and stays byte for byte what it was, with its row. */
  @Test
  void thePdfOfTheInvoiceStaysAsItIs() {
    OrderId order = invoicing.invoiced();
    InvoicePdf before = invoice.pdfOf(order);
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(order)));
    String row = invoiceRowOf(order);

    takeBack(order);
    awaitThePdfOf(order);
    InvoicePdf note = invoice.creditNotePdfOf(order);

    assertThat(invoice.pdfOf(order)).isEqualTo(before);
    assertThat(invoiceRowOf(order)).isEqualTo(row);
    assertThat(note.fileName()).isNotEqualTo(before.fileName());
    assertThat(sha256(fileIn(note))).isEqualTo(sha256Of(order)).isNotEqualTo(sha256(fileIn(before)));
  }

  /** M9: what the PDF is drawn from, field by field: its own lines and sums, and the invoice as it was issued. */
  @Test
  void theCreditNoteIsReadBackAsItWasIssued() {
    IssueInvoice asked =
        asked(
            UP,
            KARNATAKA,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 0, 0, 35_847_46),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 0, 0, 47_57),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 0, 0, 7_32),
            fee(Kind.CASH_FEE, 500, 1_00, 95, 0, 0, 5));
    byte[] signature = database.queryForObject("SELECT picture FROM invoice.store_signature", byte[].class);
    invoicing.at(dayOf(LONG_AGO, 1)).issue(asked);
    IssuedCreditNote note =
        invoicing.creditNotesAt(dayOf(YEAR, 7)).issue(asked.order(), CreditNoteReason.RETURNED);
    invoicing.complete(inBengaluru("PK"));

    UUID id = database.queryForObject("SELECT id FROM invoice.credit_notes WHERE number = ?", UUID.class, note.number());
    PrintedCreditNote printed = shop.getBean(CreditNotePdfBook.class).printed(id);

    assertThat(printed.id()).isEqualTo(id);
    assertThat(printed.number()).isEqualTo(note.number());
    assertThat(printed.issuedAt()).isEqualTo(dayOf(YEAR, 7));
    assertThat(printed.reason()).isEqualTo(CreditNoteReason.RETURNED);
    assertThat(printed.invoice().number()).isEqualTo(note.invoice());
    assertThat(printed.invoice().issuedAt()).isEqualTo(dayOf(LONG_AGO, 1));
    assertThat(printed.invoice().asked()).isEqualTo(asked);
    assertThat(printed.invoice().seller()).isEqualTo(inLucknow("PK").details());
    assertThat(printed.invoice().signature()).isEqualTo(signature);
  }

  /** M10: an order whose invoice stands, and one that was not shipped. */
  @Test
  void anOrderWithoutACreditNoteHasNoPdf() {
    refuses(invoicing.invoiced(), InvoiceErrorCode.CREDIT_NOTE_NOT_FOUND);
    refuses(new OrderId(UUID.randomUUID()), InvoiceErrorCode.CREDIT_NOTE_NOT_FOUND);
  }

  /** M11: the database holds one row for a credit note, of a file that has the form of a SHA-256. */
  @Test
  void theTableTakesOnePdfForACreditNote() {
    IssuedCreditNote note = takeBack(invoicing.invoiced());
    invoice.creditNotePdfOf(note.order());
    String another =
        "INSERT INTO invoice.credit_note_pdfs SELECT id, repeat('%s', 64), now() FROM invoice.credit_notes WHERE number = ?";

    assertThatThrownBy(() -> database.update(another.formatted("a"), note.number()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("credit_note_pdfs_pkey");
    assertThatThrownBy(() -> database.update(another.formatted("A"), note.number()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("credit_note_pdfs_sha256_form");
    assertThatThrownBy(
            () ->
                database.update("INSERT INTO invoice.credit_note_pdfs VALUES (gen_random_uuid(), repeat('a', 64), now())"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("credit_note_pdfs_credit_note_id_fkey");
  }

  /** M12: also whoever owns the tables. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE invoice.credit_note_pdfs SET sha256 = repeat('a', 64)", "DELETE FROM invoice.credit_note_pdfs"
      })
  void nobodyPutsAnotherFileInItsPlace(String change) {
    invoice.creditNotePdfOf(takeBack(invoicing.invoiced()).order());

    assertThat(TableOwner.tries(change)).contains("issued_stays");
    assertThatThrownBy(() -> database.update(change))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  private IssuedCreditNote takeBack(OrderId order) {
    return invoicing.creditNotesAt(dayOf(YEAR, 7)).issue(order, CreditNoteReason.SENT_BACK);
  }

  private void awaitThePdfOf(OrderId order) {
    await().until(() -> "COMPLETED".equals(invoicing.creditNotePdfEventOf(order)));
  }

  private void refuses(OrderId order, InvoiceErrorCode code) {
    assertThatThrownBy(() -> invoice.creditNotePdfOf(order))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code))
        .hasMessageNotContainingAny("Priya", "Lotus");
  }

  /** Null while the credit note has no PDF. */
  private String sha256Of(OrderId order) {
    return database.queryForObject(
        """
        SELECT max(p.sha256)
          FROM invoice.credit_note_pdfs p JOIN invoice.credit_notes note ON note.id = p.credit_note_id
               JOIN invoice.invoices i ON i.id = note.invoice_id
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
