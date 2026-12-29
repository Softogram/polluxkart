package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfChallans;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static com.polluxkart.invoice.internal.SeenInvoices.SEEN_CHALLANS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.Photo;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.ChallanIssued;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/**
 * One delivery challan sends the goods of an invoice again, for a replacement, and leaves the invoice as it is (#434).
 * The ids are those of the test plan, docs/design/test/issue-434-delivery-challan.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class ChallansTest {

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;

  private Invoicing invoicing;

  @BeforeEach
  void aShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
  }

  @AfterEach
  void asANewShopHasThem() {
    FAILING.clear();
    invoicing.asANewShopHasThem();
  }

  /** C1: every column of the challan and of its lines. Only the goods travel, at their taxable value; the fees do not. */
  @Test
  void aChallanCarriesTheGoodsOfItsInvoice() {
    IssueInvoice asked =
        asked(
            UP,
            UP,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 17_923_73, 17_923_73, 0),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 23_79, 23_78, 0),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 3_66, 3_66, 0),
            fee(Kind.CASH_FEE, 1800, 50_00, 42_37, 3_82, 3_81, 0));
    IssuedInvoice issued = invoicing.at(dayOf(LONG_AGO, 1)).issue(asked);
    FinancialYear year = ownYearOfChallans();
    Instant noon = dayOf(year, 40);

    IssuedChallan challan = invoicing.challansAt(noon).issue(asked.order());

    String number = "DC/" + year.inShort() + "/000001";
    assertThat(challan)
        .isEqualTo(
            new IssuedChallan(
                asked.order(), number, noon, issued.number(), issued.issuedAt(), new Money(2_00_103_97)));
    assertThat(invoice.challansOf(List.of(asked.order()))).as("read back").containsExactly(challan);
    String signature = database.queryForObject("SELECT sha256 FROM invoice.store_signature", String.class);
    assertThat(database.queryForMap("SELECT * FROM invoice.challans WHERE number = ?", number))
        .hasSize(15)
        .containsKey("id")
        .containsEntry("invoice_id", invoicing.invoiceOf(asked.order()))
        .containsEntry("number", number)
        .containsEntry("financial_year", year.begins())
        .containsEntry("sequence_number", 1L)
        .containsEntry("issued_at", Timestamp.from(noon))
        .containsEntry("seller_legal_name", "Example Traders")
        .containsEntry("seller_gstin", TaxSettingsPage.GSTIN_OF_UP)
        .containsEntry("seller_address_line1", "1 Example Road")
        .containsEntry("seller_address_line2", "Example Market")
        .containsEntry("seller_city", "Lucknow")
        .containsEntry("seller_state", "UTTAR_PRADESH")
        .containsEntry("seller_pincode", "226001")
        .containsEntry("signature_sha256", signature)
        .containsEntry("taxable_paise", 2_00_103_97L);
    assertThat(
            database.queryForList(
                """
                SELECT position || ' ' || concat_ws('|', name, brand, choices, hsn_code) || ' x ' || quantity || ' = '
                       || line.taxable_paise
                  FROM invoice.challan_lines line JOIN invoice.challans challan ON challan.id = line.challan_id
                 WHERE challan.number = ? ORDER BY position
                """,
                String.class,
                number))
        .containsExactly("1 Galaxy S26|Samsung|Black|85171300 x 2 = 19915254", "2 USB-C cable|Samsung|Black|85171300 x 1 = 95143");
  }

  /** C2: a repeat gets the same challan, with the consigner of its own moment, also after the shop changed. */
  @Test
  void aRepeatGetsTheChallanOfTheOrderAgain() {
    FinancialYear year = ownYearOfChallans();
    FinancialYear next = ownYearOfChallans();
    OrderId order = invoicing.invoiced();
    IssuedChallan first = invoicing.challansAt(dayOf(year, 1)).issue(order);
    String before = invoicing.everythingOfChallan(order);

    assertThat(invoicing.challansAt(dayOf(year, 2)).issue(order)).isEqualTo(first);
    invoicing.complete(inBengaluru("PK"));
    assertThat(invoicing.challansAt(dayOf(next, 1)).issue(order)).as("the shop has moved").isEqualTo(first);
    invoicing.asANewShopHasThem();
    assertThat(invoicing.challansAt(dayOf(next, 2)).issue(order)).as("without any settings").isEqualTo(first);

    assertThat(invoicing.everythingOfChallan(order)).isEqualTo(before).contains(TaxSettingsPage.GSTIN_OF_UP);
    assertThat(invoicing.challansOf(year)).containsExactly(first.number());
    assertThat(invoicing.challansOf(next)).isEmpty();
  }

  /** C3: what the shop cannot send again, and what it cannot write on a challan. Nothing is saved, no number counted. */
  @Test
  void whatCannotBeSentAgainIsRefused() {
    FinancialYear year = ownYearOfChallans();
    Challans challans = invoicing.challansAt(dayOf(year, 1));
    var notShipped = new OrderId(UUID.randomUUID());
    OrderId takenBack = invoicing.invoiced();
    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(takenBack, CreditNoteReason.RETURNED);
    OrderId waiting = invoicing.invoiced();

    refuses(challans, notShipped, InvoiceErrorCode.INVOICE_NOT_FOUND);
    refuses(challans, takenBack, InvoiceErrorCode.INVOICE_TAKEN_BACK);
    database.update("UPDATE invoice.store_signature SET picture = NULL, sha256 = NULL");
    refuses(challans, waiting, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);
    invoicing.asANewShopHasThem();
    refuses(challans, waiting, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);

    assertThat(challans.of(List.of(notShipped, takenBack, waiting))).isEmpty();
    assertThat(invoicing.challansOf(year)).isEmpty();
    assertThat(invoicing.lastChallanCounted(year)).isNull();
    invoicing.complete(inLucknow("PK"));
    assertThat(challans.issue(waiting).number()).as("once the shop is whole").isEqualTo("DC/" + year.inShort() + "/000001");
  }

  /**
   * C7 of #435: the check that the ship step of a replacement makes before its request refuses exactly as issuing
   * would, and issues, counts and holds nothing. An order that has its challan passes, whatever the settings are now.
   */
  @Test
  void theCheckBeforeAReplacementRefusesAsIssuingWould() {
    FinancialYear year = ownYearOfChallans();
    Challans challans = invoicing.challansAt(dayOf(year, 1));
    var notShipped = new OrderId(UUID.randomUUID());
    OrderId takenBack = invoicing.invoiced();
    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(takenBack, CreditNoteReason.RETURNED);
    OrderId waiting = invoicing.invoiced();
    OrderId sent = invoicing.invoiced();
    IssuedChallan first = challans.issue(sent);

    checkRefuses(challans, notShipped, InvoiceErrorCode.INVOICE_NOT_FOUND);
    checkRefuses(challans, takenBack, InvoiceErrorCode.INVOICE_TAKEN_BACK);
    challans.requireIssuable(waiting);
    database.update("UPDATE invoice.store_signature SET picture = NULL, sha256 = NULL");
    checkRefuses(challans, waiting, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);
    invoicing.asANewShopHasThem();
    checkRefuses(challans, waiting, InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE);
    challans.requireIssuable(sent);

    assertThat(challans.of(List.of(notShipped, takenBack, waiting))).isEmpty();
    assertThat(invoicing.challansOf(year)).containsExactly(first.number());
    assertThat(invoicing.lastChallanCounted(year)).isEqualTo(1L);
  }

  /**
   * C4: the goods leave from the shop of today. After a move to another state and a new signature, the challan has the
   * new consigner, and the invoice keeps the old one.
   */
  @Test
  void theConsignerIsTheShopOfToday() {
    OrderId order = invoicing.invoiced();
    String invoiceBefore = invoicing.everythingOf(order);
    invoicing.complete(inBengaluru("PK"));
    TaxSettingsAdmin admin = invoicing.settingsAt(Instant.parse("2001-06-02T00:00:00Z"));
    admin.changeSignature(new UserId(UUID.randomUUID()), admin.read().signature().version(), Photo.jpeg(420, 210));
    String signature = database.queryForObject("SELECT sha256 FROM invoice.store_signature", String.class);

    invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(order);

    Map<String, Object> challan =
        database.queryForMap("SELECT * FROM invoice.challans WHERE id = ?", invoicing.challanOf(order));
    assertThat(challan)
        .containsEntry("seller_legal_name", "Example Traders South")
        .containsEntry("seller_gstin", TaxSettingsPage.GSTIN_OF_KARNATAKA)
        .containsEntry("seller_address_line2", null)
        .containsEntry("seller_city", "Bengaluru")
        .containsEntry("seller_state", "KARNATAKA")
        .containsEntry("seller_pincode", "560001")
        .containsEntry("signature_sha256", signature);
    assertThat(invoicing.everythingOf(order))
        .isEqualTo(invoiceBefore)
        .contains(TaxSettingsPage.GSTIN_OF_UP)
        .doesNotContain(signature);
  }

  /** C5: one event for each challan, after its transaction; none for a repeat, none for one never saved. */
  @Test
  void eachChallanIsToldOfOnce(CapturedOutput output) {
    Challans challans = invoicing.challansAt(dayOf(ownYearOfChallans(), 1));
    OrderId failing = invoicing.invoiced();
    FAILING.add(failing);
    assertThatThrownBy(() -> challans.issue(failing)).hasMessage("the power went out");
    OrderId order = invoicing.invoiced();

    IssuedChallan challan = challans.issue(order);
    challans.issue(order);

    assertThat(invoicing.timesTold("test.seen_challan_issued", order)).isOne();
    assertThat(invoicing.timesTold("test.seen_challan_issued", failing)).isZero();
    await()
        .untilAsserted(
            () ->
                assertThat(heardOf(order))
                    .containsExactly(new ChallanIssued(order, challan.number(), challan.issuedAt())));
    assertThat(challans.of(List.of(failing))).as("nothing of the failed one stays").isEmpty();
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments", "Baner Road");
  }

  private static List<ChallanIssued> heardOf(OrderId order) {
    return SEEN_CHALLANS.stream().filter(event -> event.order().equals(order)).toList();
  }

  /** C6: the invoice, its lines, its signature and its PDF are byte for byte what they were. */
  @Test
  void theInvoiceAndItsPdfStayAsTheyAre() {
    OrderId order = invoicing.invoiced();
    IssuedInvoice issued = invoice.invoicesOf(List.of(order)).getFirst();
    InvoicePdf pdf = invoice.pdfOf(order);
    String row = pdfRowOf(order);
    String before = invoicing.everythingOf(order);

    invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(order);

    assertThat(invoicing.everythingOf(order)).isEqualTo(before);
    assertThat(pdfRowOf(order)).isEqualTo(row);
    assertThat(invoice.pdfOf(order)).isEqualTo(pdf);
    assertThat(invoice.invoicesOf(List.of(order))).containsExactly(issued);
    assertThat(invoice.creditNotesOf(List.of(order))).isEmpty();
  }

  private static void checkRefuses(Challans challans, OrderId order, InvoiceErrorCode code) {
    assertThatThrownBy(() -> challans.requireIssuable(order))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code));
  }

  private static void refuses(Challans challans, OrderId order, InvoiceErrorCode code) {
    assertThatThrownBy(() -> challans.issue(order))
        .isInstanceOfSatisfying(ServiceException.class, refused -> assertThat(refused.errorCode()).isEqualTo(code));
  }

  private String pdfRowOf(OrderId order) {
    return database.queryForObject(
        "SELECT to_jsonb(pdf)::text FROM invoice.invoice_pdfs pdf WHERE invoice_id = ?",
        String.class,
        invoicing.invoiceOf(order));
  }
}
