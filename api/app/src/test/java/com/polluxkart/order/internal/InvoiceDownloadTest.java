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
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedInvoice;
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
 * Who may download the PDF of an invoice, asked as their browsers ask (#156). It holds a name and an address, so its
 * buyer and admins get it, and nobody else learns that it exists. The ids are those of the test plan.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class InvoiceDownloadTest {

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
  void anOrderOfPriyas() {
    admin = people.admin(port).browser();
    TaxSettingsPage.complete(admin);
    priya = people.shopper(port);
    order =
        new OrderWalk(database, transactions, states).placedAt(new UserId(priya.id()), PLACED, 2, true, true);
  }

  @AfterEach
  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  /** A1: the shopper who bought it, with everything that the order stored. */
  @Test
  void theBuyerDownloadsTheInvoice(CapturedOutput output) throws IOException {
    IssuedInvoice issued = ship();

    byte[] pdf = priya.browser().download(addressOf(order.number()));

    assertThat(textOf(pdf))
        .contains(issued.number(), order.number(), "21 December 2026", "Cash on delivery")
        .contains("Priya Sharma", "Flat 4B, Lotus Apartments", "Gomti Nagar", "Lucknow 226010")
        // Rs 59,998 less Rs 5,000, and Rs 49 for paying in cash.
        .contains("Galaxy A56 1", "Galaxy A56 2", "Fee for cash on delivery", "5,000.00", "55,047.00");
    assertThat(priya.browser().headerOfLastAnswer("Content-Type")).containsExactly("application/pdf");
    assertThat(priya.browser().headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"invoice-" + issued.number().replace('/', '-') + ".pdf\"");
    assertThat(priya.browser().headerOfLastAnswer("Cache-Control"))
        .as("neither the browser nor anything on the way keeps it")
        .singleElement()
        .asString()
        .contains("no-store");
    assertThat(priya.browser().download(addressOf(order.number()))).as("again").isEqualTo(pdf);
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments", "Gomti Nagar");
  }

  /** A2: exactly as an order that does not exist, and invoice is not even asked. */
  @Test
  void anotherShopperLearnsNothing() {
    ship();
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
    ship();

    assertThat(admin.get(addressOf(order.number())).code()).isEqualTo("order_not_found");
  }

  /** A3 */
  @Test
  void whoeverIsNotSignedInIsAskedToSignIn() {
    IssuedInvoice issued = ship();
    Browser stranger = new Browser(port);

    assertThat(stranger.get(addressOf(order.number())).status()).isEqualTo(401);
    assertThat(stranger.get(adminsAddressOf(issued.number())).status()).isEqualTo(401);
  }

  /** A4: an order that was not shipped, on its page and at its download. */
  @Test
  void anOrderWithoutAnInvoiceSaysSo() {
    assertThat(read(priya.browser(), "/api/v1/orders/" + order.number()).required("invoiceNumber").isNull()).isTrue();
    assertThat(read(admin, "/api/v1/admin/orders/" + order.number()).required("invoiceNumber").isNull()).isTrue();

    Answer answer = priya.browser().get(addressOf(order.number()));

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("invoice_not_found");
  }

  /** A5: both pages name the invoice once there is one, so that they can offer it. */
  @Test
  void theOrderNamesItsInvoice() {
    IssuedInvoice issued = ship();

    assertThat(read(priya.browser(), "/api/v1/orders/" + order.number()).required("invoiceNumber").asString())
        .isEqualTo(issued.number());
    assertThat(read(admin, "/api/v1/admin/orders/" + order.number()).required("invoiceNumber").asString())
        .isEqualTo(issued.number());
  }

  /** A6: the same file, by the number of the invoice. */
  @Test
  void anAdminDownloadsAnyInvoice() {
    IssuedInvoice issued = ship();

    byte[] pdf = admin.download(adminsAddressOf(issued.number()));

    assertThat(pdf).isEqualTo(priya.browser().download(addressOf(order.number())));
    assertThat(admin.headerOfLastAnswer("Content-Type")).containsExactly("application/pdf");
    assertThat(admin.headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"invoice-" + issued.number().replace('/', '-') + ".pdf\"");
    assertThat(admin.headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
  }

  /** A6: a number that no invoice has, and one that is none. */
  @ParameterizedTest
  @ValueSource(strings = {"PK/26-27/999999", "pk/26-27/000001", "PK/26-27/1", "PK/26-27/_____1"})
  void anUnknownNumberHasNoInvoice(String number) {
    Answer answer = admin.get(adminsAddressOf(number));

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("invoice_not_found");
  }

  /** A7: the buyer too, who has their own address for it. */
  @Test
  void aShopperMayNotAskByNumber() {
    IssuedInvoice issued = ship();

    assertThat(priya.browser().get(adminsAddressOf(issued.number())).status()).isEqualTo(403);
  }

  /** A8: the file is gone, or its store does not answer: a clear code, and no server error of ours. */
  @Test
  void aStoreThatDoesNotAnswerIsSaidPlainly(CapturedOutput output) throws IOException {
    IssuedInvoice issued = ship();
    priya.browser().download(addressOf(order.number()));
    // The event's own run may still be on its way, and would put the first file back.
    await().until(() -> "COMPLETED".equals(OrderToInvoice.pdfEventOf(database, order.id())));
    String sha256 =
        database.queryForObject(
            """
            SELECT sha256 FROM invoice.invoice_pdfs p JOIN invoice.invoices i ON i.id = p.invoice_id WHERE i.number = ?
            """,
            String.class,
            issued.number());
    Path file = Path.of(System.getProperty("java.io.tmpdir"), "polluxkart-test-invoices", sha256 + ".pdf");
    Files.write(file, "something else".getBytes(StandardCharsets.UTF_8));

    for (Answer answer :
        List.of(
            priya.browser().get(addressOf(order.number())), admin.get(adminsAddressOf(issued.number())))) {
      assertThat(answer.status()).isEqualTo(503);
      assertThat(answer.code()).isEqualTo("invoice_unavailable");
      assertThat(answer.body()).doesNotContain("Priya", "polluxkart-test-invoices", sha256);
    }
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments");
  }

  /** What the shipping will do (#149). */
  private IssuedInvoice ship() {
    return invoice.issue(OrderToInvoice.asked(database, order.id()));
  }

  private static JsonNode read(Browser browser, String path) {
    Answer answer = browser.get(path);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return Checkout.JSON.readTree(answer.body());
  }

  private static String addressOf(String order) {
    return "/api/v1/orders/" + order + "/invoice";
  }

  private static String adminsAddressOf(String invoice) {
    return "/api/v1/admin/invoices/" + invoice + "/pdf";
  }

  private static String textOf(byte[] pdf) throws IOException {
    try (var document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }
}
