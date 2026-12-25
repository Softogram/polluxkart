package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.ServiceCalls;
import com.polluxkart.invoice.OrderToInvoice;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.order.Checkout;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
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
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * Who may download the PDF of a credit note, asked as their browsers ask (#388). It holds a name and an address, so the
 * buyer of its order and admins get it, and nobody else learns that it exists. The ids are those of the test plan,
 * docs/design/test/issue-388-credit-note-pdf.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class CreditNoteDownloadTest {

  private static final Instant PLACED = Instant.parse("2026-12-21T06:30:00Z");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private InvoiceApi invoice;
  @Autowired private ServiceCalls calls;

  private Person priya;
  private Browser admin;
  private Placed order;

  @BeforeEach
  void anInvoicedOrderOfPriyas() {
    admin = people.admin(port).browser();
    TaxSettingsPage.complete(admin);
    priya = people.shopper(port);
    order =
        new OrderWalk(database, transactions, states).placedAt(new UserId(priya.id()), PLACED, 2, true, true);
    invoice.issue(OrderToInvoice.asked(database, order.id()));
  }

  @AfterEach
  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  /** A1: the shopper who bought it, with everything that the order stored. */
  @Test
  void theBuyerDownloadsTheCreditNote(CapturedOutput output) throws IOException {
    IssuedCreditNote note = takeBack();

    byte[] pdf = priya.browser().download(addressOf(order.number()));

    assertThat(textOf(pdf))
        .contains("Credit note", note.number(), note.invoice(), order.number(), "The parcel came back undelivered")
        .contains("Priya Sharma", "Flat 4B, Lotus Apartments", "Gomti Nagar", "Lucknow 226010")
        // Rs 59,998 less Rs 5,000, and Rs 49 for paying in cash.
        .contains("Galaxy A56 1", "Galaxy A56 2", "Fee for cash on delivery", "5,000.00", "55,047.00");
    assertThat(priya.browser().headerOfLastAnswer("Content-Type")).containsExactly("application/pdf");
    assertThat(priya.browser().headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"credit-note-" + note.number().replace('/', '-') + ".pdf\"");
    assertThat(priya.browser().headerOfLastAnswer("Cache-Control"))
        .as("neither the browser nor anything on the way keeps it")
        .singleElement()
        .asString()
        .contains("no-store");
    assertThat(priya.browser().download(addressOf(order.number()))).as("again").isEqualTo(pdf);
    assertThat(priya.browser().download("/api/v1/orders/" + order.number() + "/invoice"))
        .as("the invoice is another file, which stays")
        .isNotEqualTo(pdf);
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments", "Gomti Nagar");
  }

  /** A2: exactly as an order that does not exist, and invoice is not even asked. */
  @Test
  void anotherShopperLearnsNothing() {
    takeBack();
    Browser rahul = people.shopper(port).browser();
    var others = new Answer[1];

    List<String> asked = calls.causedBy(() -> others[0] = rahul.get(addressOf(order.number())));
    Answer nobodys = rahul.get(addressOf("PK2612-99999999"));

    assertThat(others[0].status()).isEqualTo(404);
    assertThat(others[0].code()).isEqualTo("order_not_found");
    assertThat(nobodys.status()).isEqualTo(404);
    assertThat(Checkout.withoutRequestId(others[0].body()).replace(order.number(), "#"))
        .isEqualTo(Checkout.withoutRequestId(nobodys.body()).replace("PK2612-99999999", "#"));
    assertThat(asked).noneMatch(call -> call.startsWith("Invoices."));
  }

  /** A2: an admin has an address of their own, so here they are a shopper like any other. */
  @Test
  void anAdminIsNobodySpecialAtTheShoppersAddress() {
    takeBack();

    assertThat(admin.get(addressOf(order.number())).code()).isEqualTo("order_not_found");
  }

  /** A3 */
  @Test
  void whoeverIsNotSignedInIsAskedToSignIn() {
    IssuedCreditNote note = takeBack();
    Browser stranger = new Browser(port);

    assertThat(stranger.get(addressOf(order.number())).status()).isEqualTo(401);
    assertThat(stranger.get(adminsAddressOf(note.number())).status()).isEqualTo(401);
  }

  /** A4: an order whose invoice stands, on its page and at its download. */
  @Test
  void anOrderWithoutACreditNoteSaysSo() {
    JsonNode page = read(priya.browser(), "/api/v1/orders/" + order.number());
    assertThat(page.required("invoiceNumber").isNull()).isFalse();
    assertThat(page.required("creditNoteNumber").isNull()).isTrue();

    Answer answer = priya.browser().get(addressOf(order.number()));

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("credit_note_not_found");
  }

  /** A5: the page names both papers, so that it can offer both. */
  @Test
  void theOrderNamesItsCreditNote() {
    IssuedCreditNote note = takeBack();

    JsonNode page = read(priya.browser(), "/api/v1/orders/" + order.number());

    assertThat(page.required("creditNoteNumber").asString()).isEqualTo(note.number());
    assertThat(page.required("invoiceNumber").asString()).isEqualTo(note.invoice());
  }

  /** A6: the same file, by the number of the credit note. */
  @Test
  void anAdminDownloadsAnyCreditNote() {
    IssuedCreditNote note = takeBack();

    byte[] pdf = admin.download(adminsAddressOf(note.number()));

    assertThat(pdf).isEqualTo(priya.browser().download(addressOf(order.number())));
    assertThat(admin.headerOfLastAnswer("Content-Type")).containsExactly("application/pdf");
    assertThat(admin.headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"credit-note-" + note.number().replace('/', '-') + ".pdf\"");
    assertThat(admin.headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
  }

  /** A6: a number that no credit note has, and some that are none. */
  @ParameterizedTest
  @ValueSource(strings = {"CN/26-27/999999", "CN/26-27/1", "CN/26-27/_____1"})
  void anUnknownNumberHasNoCreditNote(String number) {
    takeBack();

    Answer answer = admin.get(adminsAddressOf(number));

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("credit_note_not_found");
  }

  /** A7: the buyer too, who has their own address for it. */
  @Test
  void aShopperMayNotAskByNumber() {
    IssuedCreditNote note = takeBack();

    assertThat(priya.browser().get(adminsAddressOf(note.number())).status()).isEqualTo(403);
  }

  /** A8: the file is not the one that was made: a clear code, no server error of ours, and nobody's name. */
  @Test
  void aStoreThatDoesNotAnswerIsSaidPlainly(CapturedOutput output) throws IOException {
    IssuedCreditNote note = takeBack();
    // The event's own run may still be on its way, and would put the first file back.
    await().until(() -> "COMPLETED".equals(OrderToInvoice.creditNotePdfEventOf(database, order.id())));
    String sha256 =
        database.queryForObject(
            """
            SELECT sha256 FROM invoice.credit_note_pdfs p JOIN invoice.credit_notes note ON note.id = p.credit_note_id
             WHERE note.number = ?
            """,
            String.class,
            note.number());
    Path file = Path.of(System.getProperty("java.io.tmpdir"), "polluxkart-test-invoices", sha256 + ".pdf");
    Files.write(file, "something else".getBytes(StandardCharsets.UTF_8));

    for (Answer answer :
        List.of(priya.browser().get(addressOf(order.number())), admin.get(adminsAddressOf(note.number())))) {
      assertThat(answer.status()).isEqualTo(503);
      assertThat(answer.code()).isEqualTo("credit_note_unavailable");
      assertThat(answer.body()).doesNotContain("Priya", "polluxkart-test-invoices", sha256);
    }
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments");
  }

  /** What a parcel that came back will do (#152). */
  private IssuedCreditNote takeBack() {
    return invoice.issueCreditNote(order.id(), CreditNoteReason.SENT_BACK);
  }

  private static JsonNode read(Browser browser, String path) {
    Answer answer = browser.get(path);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return Checkout.JSON.readTree(answer.body());
  }

  private static String addressOf(String order) {
    return "/api/v1/orders/" + order + "/credit-note";
  }

  private static String adminsAddressOf(String creditNote) {
    return "/api/v1/admin/invoices/" + creditNote + "/pdf";
  }

  private static String textOf(byte[] pdf) throws IOException {
    try (var document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }
}
