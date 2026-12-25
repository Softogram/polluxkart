package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.KARNATAKA;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.atOnce;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.SeenInvoices.STORED;
import static com.polluxkart.invoice.internal.SeenInvoices.STORE_IS_DOWN;
import static com.polluxkart.invoice.internal.SeenInvoices.STORE_IS_SLOW;
import static com.polluxkart.invoice.internal.SeenInvoices.WAITING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.internal.persistence.InvoicePdfBook;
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
 * One PDF for each invoice, made after it was issued and then never again (#156). The ids are those of the test plan,
 * docs/design/test/issue-156-invoice-pdf-download.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class InvoicePdfsTest {

  /** Where the tests keep them, as their application.yml says. */
  private static final Path STORE = Path.of(System.getProperty("java.io.tmpdir"), "polluxkart-test-invoices");

  /** One for all tests here, because none of them asks for a certain number. */
  private static final FinancialYear YEAR = ownYear();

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
  void anIssuedInvoiceGetsItsPdf(CapturedOutput output) throws IOException {
    IssuedInvoice issued = issue();

    await().until(() -> sha256Of(issued.order()) != null);

    String sha256 = sha256Of(issued.order());
    byte[] stored = Files.readAllBytes(STORE.resolve(sha256 + ".pdf"));
    assertThat(sha256(stored)).isEqualTo(sha256);
    InvoicePdf handedOut = invoice.pdfOf(issued.order());
    assertThat(Base64.getDecoder().decode(handedOut.base64())).isEqualTo(stored);
    assertThat(handedOut.fileName()).isEqualTo("invoice-" + issued.number().replace('/', '-') + ".pdf");
    assertThat(textOf(stored)).contains(issued.number(), "Example Traders", "Priya Sharma", "1,18,000.00");
    assertThat(Logs.withEvent(output, "invoice_pdf_stored"))
        .filteredOn(line -> line.path("invoice").asString("").equals(issued.number()))
        .hasSize(1);
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments", "Example Traders");
  }

  /** M2: whoever comes first makes it, also when many ask at once and beside the event. */
  @Test
  void manyAtOnceGetOneAndTheSame() throws InterruptedException {
    IssuedInvoice issued = issue();
    Callable<InvoicePdf> ask = () -> invoice.pdfOf(issued.order());

    List<Object> answers = atOnce(Collections.nCopies(8, ask));

    assertThat(answers).hasOnlyElementsOfType(InvoicePdf.class);
    assertThat(answers).as("eight times the same file").hasSize(8).containsOnly(answers.getFirst());
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(issued.order())));
    assertThat(sha256Of(issued.order())).isEqualTo(sha256(fileIn(answers.getFirst())));
    assertThat(STORED.stream().filter(name -> name.equals(sha256Of(issued.order()) + ".pdf")).distinct()).hasSize(1);
  }

  /** M3: an order is shipped while the store does not answer, and its PDF comes when the event is tried again. */
  @Test
  void theStoreMayBeDownWhenAnInvoiceIsIssued() {
    STORE_IS_DOWN.set(true);
    IssuedInvoice issued = issue();
    await().until(() -> "FAILED".equals(invoicing.pdfEventOf(issued.order())));

    assertThat(invoice.invoicesOf(List.of(issued.order()))).as("the invoice stands").containsExactly(issued);
    assertThat(sha256Of(issued.order())).as("no row without its file").isNull();
    refuses(issued.order(), InvoiceErrorCode.INVOICE_UNAVAILABLE);

    STORE_IS_DOWN.set(false);
    // As the job event_retry hands it to its listener again.
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            // It takes the oldest ones first and filters after that, and other tests leave many behind.
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(event -> event.getEvent().toString().contains(issued.order().value().toString())));
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(issued.order())));
    assertThat(sha256Of(issued.order())).isNotNull();
    assertThat(invoice.pdfOf(issued.order()).base64()).isNotEmpty();
  }

  /** M4: also when the event gave up, the first download makes the PDF. */
  @Test
  void aDownloadMakesWhatTheEventCouldNot() {
    STORE_IS_DOWN.set(true);
    IssuedInvoice issued = issue();
    await().until(() -> "FAILED".equals(invoicing.pdfEventOf(issued.order())));
    STORE_IS_DOWN.set(false);

    InvoicePdf first = invoice.pdfOf(issued.order());

    assertThat(sha256Of(issued.order())).isEqualTo(sha256(fileIn(first)));
    assertThat(invoice.pdfOf(issued.order())).isEqualTo(first);
  }

  /** M13: more PDFs than the shop has connections wait for a slow store, and the shop goes on meanwhile. */
  @Test
  void aSlowStoreKeepsNoConnectionOfTheDatabase() throws SQLException {
    HikariDataSource connections = shop.getBean(DataSource.class).unwrap(HikariDataSource.class);
    int many = connections.getMaximumPoolSize() + 2;
    var slow = new CountDownLatch(1);
    STORE_IS_SLOW.set(slow);
    try {
      List<IssuedInvoice> issued = Stream.generate(this::issue).limit(many).toList();

      await().atMost(Duration.ofSeconds(20)).until(() -> WAITING.get() == many);

      assertThat(connections.getHikariPoolMXBean().getActiveConnections()).as("in use while all wait").isZero();
      slow.countDown();
      await()
          .atMost(Duration.ofSeconds(20))
          .until(() -> issued.stream().allMatch(each -> "COMPLETED".equals(invoicing.pdfEventOf(each.order()))));
    } finally {
      STORE_IS_SLOW.set(null);
      slow.countDown();
    }
  }

  /** M5: somebody has changed the file. It is not handed out, and no other one takes its place. */
  @Test
  void aChangedFileIsNeverHandedOut(CapturedOutput output) throws IOException {
    IssuedInvoice issued = issue();
    invoice.pdfOf(issued.order());
    // The event's own run may still be on its way, and would put the first file back.
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(issued.order())));
    String sha256 = sha256Of(issued.order());
    Path file = STORE.resolve(sha256 + ".pdf");
    byte[] changed = Files.readAllBytes(file);
    changed[changed.length / 2]++;
    Files.write(file, changed);

    refuses(issued.order(), InvoiceErrorCode.INVOICE_UNAVAILABLE);

    assertThat(Files.readAllBytes(file)).as("left as it is, for whoever looks into it").isEqualTo(changed);
    assertThat(sha256Of(issued.order())).isEqualTo(sha256);
    assertThat(Logs.withEvent(output, "invoice_pdf_changed"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("invoice").asString("")).isEqualTo(issued.number()));
    Logs.assertNeverMention(output, "Priya Sharma", "Flat 4B, Lotus Apartments");
  }

  /** M6: the store lost it, or does not answer. */
  @Test
  void aMissingFileIsNotMadeAnew() throws IOException {
    IssuedInvoice issued = issue();
    InvoicePdf before = invoice.pdfOf(issued.order());
    Path file = STORE.resolve(sha256Of(issued.order()) + ".pdf");
    byte[] kept = Files.readAllBytes(file);
    // The event's own run may still be on its way, and would put the file back.
    await().until(() -> "COMPLETED".equals(invoicing.pdfEventOf(issued.order())));
    Files.delete(file);

    refuses(issued.order(), InvoiceErrorCode.INVOICE_UNAVAILABLE);
    assertThat(file).doesNotExist();

    Files.write(file, kept);
    assertThat(invoice.pdfOf(issued.order())).isEqualTo(before);
  }

  /** M7: the PDF says what the invoice copied, whatever the shop has become since. */
  @Test
  void aLatePdfShowsTheShopAsItWas() throws IOException {
    STORE_IS_DOWN.set(true);
    IssuedInvoice issued = issue();
    await().until(() -> "FAILED".equals(invoicing.pdfEventOf(issued.order())));
    invoicing.complete(inBengaluru("PK"));
    STORE_IS_DOWN.set(false);

    String text = textOf(fileIn(invoice.pdfOf(issued.order())));

    assertThat(text)
        .contains("1 Example Road", "Lucknow 226001", "GSTIN 09AAAAA0000A1Z0")
        .doesNotContain("Bengaluru", "29AAAAA0000A1ZY", "Sample Street");
  }

  /** M12: what the PDF is drawn from is the invoice as it was issued, field by field, whatever changed since. */
  @Test
  void theInvoiceIsReadBackAsItWasIssued() {
    IssueInvoice asked =
        asked(
            UP,
            KARNATAKA,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 0, 0, 35_847_46),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 0, 0, 47_57),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 0, 0, 7_32),
            fee(Kind.CASH_FEE, 500, 1_00, 95, 0, 0, 5));
    byte[] signature = database.queryForObject("SELECT picture FROM invoice.store_signature", byte[].class);
    IssuedInvoice issued = invoicing.at(dayOf(YEAR, 7)).issue(asked);
    invoicing.complete(inBengaluru("PK"));

    UUID id =
        database.queryForObject(
            "SELECT id FROM invoice.invoices WHERE order_id = ?", UUID.class, asked.order().value());
    PrintedInvoice printed = shop.getBean(InvoicePdfBook.class).printed(id);

    assertThat(printed.asked()).isEqualTo(asked);
    assertThat(printed.seller()).isEqualTo(inLucknow("PK").details());
    assertThat(printed.signature()).isEqualTo(signature);
    assertThat(printed.number()).isEqualTo(issued.number());
    assertThat(printed.issuedAt()).isEqualTo(dayOf(YEAR, 7));
    assertThat(printed.id()).isEqualTo(id);
  }

  /** M8: an order that was not shipped. */
  @Test
  void anOrderWithoutAnInvoiceHasNoPdf() {
    refuses(new OrderId(UUID.randomUUID()), InvoiceErrorCode.INVOICE_NOT_FOUND);
  }

  /** M9: the database holds one row for an invoice, of a file that has the form of a SHA-256. */
  @Test
  void theTableTakesOnePdfForAnInvoice() {
    IssuedInvoice issued = issue();
    invoice.pdfOf(issued.order());
    String another =
        "INSERT INTO invoice.invoice_pdfs SELECT id, repeat('%s', 64), now() FROM invoice.invoices WHERE order_id = ?";

    assertThatThrownBy(() -> database.update(another.formatted("a"), issued.order().value()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("invoice_pdfs_pkey");
    assertThatThrownBy(() -> database.update(another.formatted("A"), issued.order().value()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("invoice_pdfs_sha256_form");
    assertThatThrownBy(
            () -> database.update("INSERT INTO invoice.invoice_pdfs VALUES (gen_random_uuid(), repeat('a', 64), now())"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("invoice_pdfs_invoice_id_fkey");
  }

  /** M10: also whoever owns the tables. */
  @ParameterizedTest
  @ValueSource(
      strings = {"UPDATE invoice.invoice_pdfs SET sha256 = repeat('a', 64)", "DELETE FROM invoice.invoice_pdfs"})
  void nobodyPutsAnotherFileInItsPlace(String change) {
    invoice.pdfOf(issue().order());

    assertThat(TableOwner.tries(change)).contains("issued_stays");
    assertThatThrownBy(() -> database.update(change))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** M11: its text names the file alone, wherever it is written down. */
  @Test
  void thePdfIsNotForALog() {
    assertThat(new InvoicePdf("invoice-PK-26-27-000123.pdf", "c29tZWJvZHk="))
        .hasToString("[invoice-PK-26-27-000123.pdf]");
  }

  private IssuedInvoice issue() {
    IssueInvoice asked = phone();
    return invoicing.at(dayOf(YEAR, 7)).issue(asked);
  }

  private void refuses(OrderId order, InvoiceErrorCode code) {
    assertThatThrownBy(() -> invoice.pdfOf(order))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code))
        .hasMessageNotContainingAny("Priya", "Lotus");
  }

  /** Null while the invoice has no PDF. */
  private String sha256Of(OrderId order) {
    return database.queryForObject(
        """
        SELECT max(p.sha256) FROM invoice.invoice_pdfs p JOIN invoice.invoices i ON i.id = p.invoice_id
         WHERE i.order_id = ?
        """,
        String.class,
        order.value());
  }

  private static byte[] fileIn(Object pdf) {
    return Base64.getDecoder().decode(((InvoicePdf) pdf).base64());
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
