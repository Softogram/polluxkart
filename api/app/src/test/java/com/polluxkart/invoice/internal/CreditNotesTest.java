package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.SeenInvoices.FAILING;
import static com.polluxkart.invoice.internal.SeenInvoices.SEEN_CREDIT_NOTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.invoice.api.CreditNoteIssued;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
 * One credit note takes a whole invoice back, to the paisa, and leaves the invoice as it is (#157). The ids are those
 * of the test plan, docs/design/test/issue-157-credit-notes.md.
 */
@IntegrationTest
@Import(SeenInvoices.class)
@ExtendWith(OutputCaptureExtension.class)
class CreditNotesTest {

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

  /** C1: every column of the credit note and of its lines, read back from the tables. */
  @Test
  void aCreditNoteHoldsTheSumsAndTheLinesOfItsInvoice() {
    IssueInvoice asked =
        asked(
            UP,
            UP,
            goods("Galaxy S26", 1800, 1_18_000_00, 2, 1_000_00, 1_99_152_54, 17_923_73, 17_923_73, 0),
            goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 23_79, 23_78, 0),
            fee(Kind.DELIVERY_FEE, 1800, 48_00, 40_68, 3_66, 3_66, 0),
            fee(Kind.DELIVERY_FEE, 500, 1_00, 95, 3, 2, 0));
    IssuedInvoice issued = invoicing.at(dayOf(LONG_AGO, 1)).issue(asked);
    FinancialYear year = ownYearOfCreditNotes();
    Instant noon = dayOf(year, 40);

    IssuedCreditNote note = invoicing.creditNotesAt(noon).issue(asked.order(), CreditNoteReason.RETURNED);

    String number = "CN/" + year.inShort() + "/000001";
    assertThat(note)
        .isEqualTo(
            new IssuedCreditNote(
                asked.order(),
                number,
                noon,
                issued.number(),
                issued.issuedAt(),
                CreditNoteReason.RETURNED,
                asked.total()));
    assertThat(invoice.creditNotesOf(List.of(asked.order()))).as("read back").containsExactly(note);
    assertThat(
            database.queryForMap(
                "SELECT * FROM invoice.credit_notes WHERE invoice_id = ?", invoicing.invoiceOf(asked.order())))
        .hasSize(13)
        .containsKey("id")
        .containsEntry("number", number)
        .containsEntry("financial_year", year.begins())
        .containsEntry("sequence_number", 1L)
        .containsEntry("issued_at", Timestamp.from(noon))
        .containsEntry("reason", "RETURNED")
        .containsEntry("discount_paise", 1_000_00L)
        .containsEntry("total_paise", 2_36_048_00L)
        .containsEntry("taxable_paise", 2_00_145_60L)
        .containsEntry("cgst_paise", 17_951_21L)
        .containsEntry("sgst_paise", 17_951_19L)
        .containsEntry("igst_paise", 0L);
    assertThat(
            database.queryForList(
                """
                SELECT position || ' ' || kind || ' ' || concat_ws('|', name, brand, choices, hsn_code) || ' at '
                       || gst_rate_bps || ': ' || unit_price_paise || ' x ' || quantity || ' = ' || amount_paise || ' - '
                       || line.discount_paise || ', ' || line.taxable_paise || ' + ' || line.cgst_paise || ' + '
                       || line.sgst_paise || ' + ' || line.igst_paise
                  FROM invoice.credit_note_lines line JOIN invoice.credit_notes note ON note.id = line.credit_note_id
                 WHERE note.number = ? ORDER BY position
                """,
                String.class,
                number))
        .containsExactly(
            "1 GOODS Galaxy S26|Samsung|Black|85171300 at 1800: 11800000 x 2 = 23600000 - 100000, 19915254 + 1792373 + 1792373 + 0",
            "2 GOODS USB-C cable|Samsung|Black|85171300 at 500: 99900 x 1 = 99900 - 0, 95143 + 2379 + 2378 + 0",
            "3 DELIVERY_FEE  at 1800: 4800 x 1 = 4800 - 0, 4068 + 366 + 366 + 0",
            "4 DELIVERY_FEE  at 500: 100 x 1 = 100 - 0, 95 + 3 + 2 + 0");
  }

  /** C2: an invoice to another state has IGST, and the credit note takes that back. */
  @Test
  void theTaxOfAnInvoiceToAnotherStateIsTakenBackAsIgst() {
    IssueInvoice asked = asked(UP, Invoicing.KARNATAKA, Invoicing.phoneLine(UP, Invoicing.KARNATAKA));
    invoicing.at(dayOf(LONG_AGO, 1)).issue(asked);

    String number =
        invoicing
            .creditNotesAt(dayOf(ownYearOfCreditNotes(), 1))
            .issue(asked.order(), CreditNoteReason.SENT_BACK)
            .number();

    assertThat(
            database.queryForMap(
                """
                SELECT total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise FROM invoice.credit_notes
                 WHERE number = ?
                """,
                number))
        .containsEntry("total_paise", 1_18_000_00L)
        .containsEntry("taxable_paise", 1_00_000_00L)
        .containsEntry("cgst_paise", 0L)
        .containsEntry("sgst_paise", 0L)
        .containsEntry("igst_paise", 18_000_00L);
  }

  /** C3: the invoice, its lines, its signature and its PDF are byte for byte what they were. */
  @Test
  void theInvoiceAndItsPdfStayAsTheyAre() {
    OrderId order = invoicing.invoiced();
    IssuedInvoice issued = invoice.invoicesOf(List.of(order)).getFirst();
    InvoicePdf pdf = invoice.pdfOf(order);
    String row = pdfRowOf(order);
    String before = invoicing.everythingOf(order);

    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(order, CreditNoteReason.SENT_BACK);

    assertThat(invoicing.everythingOf(order)).isEqualTo(before);
    assertThat(pdfRowOf(order)).isEqualTo(row);
    assertThat(invoice.pdfOf(order)).isEqualTo(pdf);
    assertThat(invoice.invoicesOf(List.of(order))).containsExactly(issued);
    assertThat(invoicing.at(dayOf(LONG_AGO, 2)).issue(phoneOf(order))).as("asked for again").isEqualTo(issued);
  }

  /** C4: a repeat gets the same credit note, also with another reason, in another year and after the shop has moved. */
  @Test
  void aRepeatGetsTheCreditNoteOfTheOrderAgain() {
    FinancialYear year = ownYearOfCreditNotes();
    FinancialYear next = ownYearOfCreditNotes();
    OrderId order = invoicing.invoiced();
    IssuedCreditNote first = invoicing.creditNotesAt(dayOf(year, 1)).issue(order, CreditNoteReason.SENT_BACK);

    assertThat(invoicing.creditNotesAt(dayOf(year, 2)).issue(order, CreditNoteReason.SENT_BACK)).isEqualTo(first);
    invoicing.complete(inBengaluru("PK"));
    assertThat(invoicing.creditNotesAt(dayOf(next, 1)).issue(order, CreditNoteReason.RETURNED)).isEqualTo(first);

    assertThat(invoicing.creditNotesOf(year)).containsExactly(first.number());
    assertThat(invoicing.creditNotesOf(next)).isEmpty();
  }

  /** C5: the seller is that of the invoice, so nothing of the settings can hold a credit note back. */
  @Test
  void aShopWithoutSettingsStillTakesAnInvoiceBack() {
    FinancialYear year = ownYearOfCreditNotes();
    OrderId order = invoicing.invoiced();
    invoicing.asANewShopHasThem();

    assertThat(invoicing.creditNotesAt(dayOf(year, 1)).issue(order, CreditNoteReason.SENT_BACK).number())
        .isEqualTo("CN/" + year.inShort() + "/000001");
  }

  /** C6 */
  @Test
  void anOrderWithoutAnInvoiceIsRefused() {
    FinancialYear year = ownYearOfCreditNotes();
    CreditNotes notes = invoicing.creditNotesAt(dayOf(year, 1));
    var notShipped = new OrderId(UUID.randomUUID());

    assertThatThrownBy(() -> notes.issue(notShipped, CreditNoteReason.SENT_BACK))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode()).isEqualTo(InvoiceErrorCode.INVOICE_NOT_FOUND));

    assertThat(notes.of(List.of(notShipped))).isEmpty();
    assertThat(invoicing.lastCreditNoteCounted(year)).isNull();
  }

  /** C7: one event for each credit note, none for a repeat, and none for one that was never saved. */
  @Test
  void eachCreditNoteIsToldOfOnce() {
    CreditNotes notes = invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1));
    OrderId failing = invoicing.invoiced();
    FAILING.add(failing);
    assertThatThrownBy(() -> notes.issue(failing, CreditNoteReason.SENT_BACK)).hasMessage("the power went out");
    OrderId order = invoicing.invoiced();

    IssuedCreditNote note = notes.issue(order, CreditNoteReason.SENT_BACK);
    notes.issue(order, CreditNoteReason.SENT_BACK);
    IssuedCreditNote next = notes.issue(invoicing.invoiced(), CreditNoteReason.SENT_BACK);

    // Each event is heard on a thread of its own, so the next one's may come first: wait for each. What is published is
    // written with the credit note, so the counts of a repeat and of a failure need no waiting.
    await().until(() -> !heardOf(order).isEmpty() && !heardOf(next.order()).isEmpty());
    assertThat(heardOf(order)).containsExactly(new CreditNoteIssued(order, note.number(), note.issuedAt()));
    assertThat(publishedFor(order)).as("none for the repeat").isEqualTo(1);
    assertThat(publishedFor(failing)).as("none for the one that was never saved").isZero();
    assertThat(heardOf(failing)).isEmpty();
  }

  private static List<CreditNoteIssued> heardOf(OrderId order) {
    return SEEN_CREDIT_NOTES.stream().filter(event -> event.order().equals(order)).toList();
  }

  private int publishedFor(OrderId order) {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'test.seen_credit_note_issued' AND serialized_event LIKE ?
        """,
        Integer.class,
        "%" + order.value() + "%");
  }

  /** C8: only the orders asked about, the oldest first, and none for an invoice that stands. */
  @Test
  void theCreditNotesOfOrdersAreThoseAskedAbout() {
    CreditNotes notes = invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1));
    IssuedCreditNote first = notes.issue(invoicing.invoiced(), CreditNoteReason.SENT_BACK);
    notes.issue(invoicing.invoiced(), CreditNoteReason.SENT_BACK);
    IssuedCreditNote third = notes.issue(invoicing.invoiced(), CreditNoteReason.RETURNED);
    OrderId stands = invoicing.invoiced();

    assertThat(invoice.creditNotesOf(List.of(third.order(), stands, first.order()))).containsExactly(first, third);
    assertThat(invoice.creditNotesOf(List.of(stands))).isEmpty();
    assertThat(invoice.creditNotesOf(List.of())).isEmpty();
  }

  /** C9: the last moment of 30 November and the first of 1 December in India, for a sale of the year before. */
  @Test
  void aLateCreditNoteIsIssuedAndTheLogSaysSo(CapturedOutput output) {
    Instant deadline =
        LocalDate.of(LONG_AGO.begins() + 1, 12, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
    OrderId inTime = invoicing.invoiced();
    OrderId tooLate = invoicing.invoiced();

    IssuedCreditNote before =
        invoicing.creditNotesAt(deadline.minusSeconds(1)).issue(inTime, CreditNoteReason.SENT_BACK);
    IssuedCreditNote after = invoicing.creditNotesAt(deadline).issue(tooLate, CreditNoteReason.SENT_BACK);

    assertThat(Logs.withEvent(output, "credit_note_after_deadline"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("creditNote").asString()).isEqualTo(after.number()).isNotEqualTo(before.number());
              assertThat(line.path("invoice").asString()).isEqualTo(after.invoice());
            });
    Logs.assertNeverMention(output, "Priya Sharma", "Lotus Apartments", "Baner Road");
  }

  private String pdfRowOf(OrderId order) {
    return database.queryForObject(
        "SELECT to_jsonb(pdf)::text FROM invoice.invoice_pdfs pdf WHERE invoice_id = ?",
        String.class,
        invoicing.invoiceOf(order));
  }

  /** What shipping would ask for this order once more. */
  private static IssueInvoice phoneOf(OrderId order) {
    IssueInvoice phone = phone();
    return new IssueInvoice(
        order,
        phone.orderNumber(),
        phone.orderedAt(),
        phone.payment(),
        phone.buyer(),
        phone.shop(),
        phone.placeOfSupply(),
        phone.lines(),
        phone.discount(),
        phone.total(),
        phone.taxable(),
        phone.cgst(),
        phone.sgst(),
        phone.igst());
  }
}
