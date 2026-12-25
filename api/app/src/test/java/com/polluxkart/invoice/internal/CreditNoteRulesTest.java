package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.shared.OrderId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What the database refuses, whatever the code of the shop does: a gap, a second credit note of an invoice, one that
 * differs from its invoice, and any change (#157). The ids are those of the test plan.
 */
@IntegrationTest
class CreditNoteRulesTest {

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Invoicing invoicing;
  private FinancialYear year;

  /** The credit note number 1 of its year. */
  private UUID issued;

  /** An invoice like the one that it took back, which still stands. */
  private UUID standing;

  @BeforeEach
  void aCreditNoteAndAnInvoiceThatStands() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
    year = ownYearOfCreditNotes();
    OrderId sentBack = invoicing.invoiced();
    invoicing.creditNotesAt(dayOf(year, 1)).issue(sentBack, CreditNoteReason.SENT_BACK);
    issued =
        database.queryForObject(
            "SELECT id FROM invoice.credit_notes WHERE invoice_id = ?", UUID.class, invoicing.invoiceOf(sentBack));
    standing = invoicing.invoiceOf(invoicing.invoiced());
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** D1: the rights of the running shop. */
  @Test
  void theShopMayOnlyAddCreditNotesAndReadThem() {
    assertThat(
            database.queryForList(
                """
                SELECT table_name || ': ' || string_agg(privilege_type, ', ' ORDER BY privilege_type)
                  FROM information_schema.table_privileges
                 WHERE grantee = 'pk_app' AND table_schema = 'invoice' AND table_name LIKE 'credit_note%'
                 GROUP BY table_name ORDER BY table_name
                """,
                String.class))
        .containsExactly(
            "credit_note_lines: INSERT, SELECT",
            "credit_note_pdfs: INSERT, SELECT",
            "credit_note_sequences: SELECT",
            "credit_notes: INSERT, SELECT");
    assertThatThrownBy(() -> database.update("DELETE FROM invoice.credit_notes"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** D2: also whoever owns the tables, such as a person who repairs something by hand. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE invoice.credit_notes SET reason = 'RETURNED'",
        "DELETE FROM invoice.credit_notes",
        "UPDATE invoice.credit_note_lines SET name = 'Something else'",
        "DELETE FROM invoice.credit_note_lines",
      })
  void nobodyChangesOrDeletesACreditNote(String change) {
    assertThat(TableOwner.tries(change)).contains("issued_stays");
  }

  /** D3: the copy with the next number is saved, so each refusal below has its own reason. */
  @Test
  void theNextNumberIsTaken() {
    assertThat(refusalOf(2, Map.of(), Map.of())).isEmpty();
    assertThat(invoicing.lastCreditNoteCounted(year)).as("rolled back with its credit note").isEqualTo(1);
  }

  /** D4: numbers other than the next one, and of another form. */
  @Test
  void anyOtherNumberIsRefused() {
    assertThat(refusalOf(3, Map.of(), Map.of())).contains("credit_notes_no_gap");
    assertThat(refusalOf(1, Map.of(), Map.of())).contains("credit_notes_number_once");
    for (String number :
        new String[] {
          "CN/" + year.inShort() + "/000003",
          "CN/26-27/000002",
          "CN/" + year.inShort() + "/0000002",
          "CN/" + year.inShort() + "/2",
          "PK/" + year.inShort() + "/000002",
          "cn/" + year.inShort() + "/000002",
        }) {
      assertThat(refusalOf(2, Map.of("number", "'" + number + "'"), Map.of()))
          .as(number)
          .contains("credit_notes_number_fits_its_parts");
    }
    assertThat(refusalOf(10_000_000, Map.of(), Map.of())).contains("credit_notes_number_length");
  }

  /** D5: the year is that of the day in India. */
  @Test
  void theYearFitsTheDay() {
    String midnight = "'%d-03-31 18:30:00+00'::timestamptz".formatted(year.begins() + 1);

    assertThat(refusalOf(2, Map.of("issued_at", midnight), Map.of())).contains("credit_notes_year_fits_the_day");
    assertThat(refusalOf(2, Map.of("issued_at", midnight + " - interval '1 microsecond'"), Map.of())).isEmpty();
    assertThat(refusalOf(2, Map.of("issued_at", "'%d-03-31 18:29:59+00'".formatted(year.begins())), Map.of()))
        .contains("credit_notes_year_fits_the_day");
  }

  /** D6 */
  @Test
  void anInvoiceIsTakenBackOnceAndForAKnownReason() {
    assertThat(refusalOf(2, Map.of("invoice_id", "invoice_id"), Map.of())).contains("credit_notes_one_for_an_invoice");
    assertThat(refusalOf(2, Map.of("reason", "'NO_LONGER_WANTED'"), Map.of())).contains("credit_notes_reason_known");
  }

  /** D7: one paisa beside the invoice, for each sum alone. */
  @ParameterizedTest
  @ValueSource(
      strings = {"discount_paise", "total_paise", "taxable_paise", "cgst_paise", "sgst_paise", "igst_paise"})
  void eachSumIsTheInvoices(String sum) {
    assertThat(refusalOf(2, Map.of(sum, sum + " + 1"), Map.of())).contains("credit_notes_equal_the_invoice");
  }

  /** D8: another value in each column of a line alone. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "position = position + 1", "kind = 'CASH_FEE'", "name = 'Galaxy S25'", "brand = 'Boat'", "choices = 'White'",
        "hsn_code = NULL", "gst_rate_bps = gst_rate_bps + 1", "unit_price_paise = unit_price_paise - 1",
        "quantity = quantity + 1", "amount_paise = amount_paise + 1", "discount_paise = discount_paise + 1",
        "taxable_paise = taxable_paise + 1", "cgst_paise = cgst_paise + 1", "sgst_paise = sgst_paise + 1",
        "igst_paise = igst_paise + 1",
      })
  void eachLineIsTheInvoices(String change) {
    String[] parts = change.split(" = ", 2);
    assertThat(refusalOf(2, Map.of(), Map.of(parts[0], parts[1]))).contains("credit_notes_equal_the_invoice");
  }

  /** D9: a credit note without its lines, and a line that joins one of yesterday. */
  @Test
  void theLinesComeWithTheirCreditNote() {
    assertThat(invoicing.refusal(() -> copyNote(2, Map.of()))).contains("credit_notes_equal_the_invoice");
    assertThat(
            invoicing.refusal(
                () -> invoicing.copyRow("credit_note_lines", "credit_note_id", issued, Map.of("position", "2"))))
        .contains("credit_notes_equal_the_invoice");
  }

  /** D10: nothing is taken back before it was sold. Only this test tries a credit note of the invoices' own year. */
  @Test
  void aCreditNoteIsNotOlderThanItsInvoice() {
    String invoiced = "(SELECT issued_at FROM invoice.invoices WHERE id = '%s')".formatted(standing);
    var sameYear = new HashMap<>(Map.of("financial_year", String.valueOf(LONG_AGO.begins())));
    sameYear.put("number", "'CN/%s/000001'".formatted(LONG_AGO.inShort()));

    sameYear.put("issued_at", invoiced);
    assertThat(refusalOf(1, sameYear, Map.of())).as("at the same moment").isEmpty();
    sameYear.put("issued_at", invoiced + " - interval '1 microsecond'");
    assertThat(refusalOf(1, sameYear, Map.of())).contains("credit_notes_after_the_invoice");
  }

  /** D11: the two series can never meet, because no invoice begins with CN. */
  @Test
  void noInvoiceBeginsAsACreditNote() {
    assertThat(TableOwner.tries("UPDATE invoice.store_settings SET invoice_prefix = 'CN'"))
        .contains("store_settings_invoice_prefix_not_reserved");
    assertThat(
            invoicing.refusal(
                () ->
                    invoicing.copyRow(
                        "invoices",
                        "id",
                        standing,
                        Map.of(
                            "id", "uuidv7()",
                            "order_id", "gen_random_uuid()",
                            "number", "'CN' || substr(number, 3)"))))
        .contains("invoices_number_not_of_a_credit_note");
  }

  /**
   * Saves a copy of the credit note and its line over the invoice that stands, with another number and some other
   * values, and takes it back.
   *
   * @return the refusal of the database, or an empty text
   */
  private String refusalOf(long running, Map<String, String> ofTheNote, Map<String, String> ofTheLine) {
    return invoicing.refusal(
        () -> {
          var line = new HashMap<>(Map.of("credit_note_id", "'" + copyNote(running, ofTheNote) + "'::uuid"));
          line.putAll(ofTheLine);
          invoicing.copyRow("credit_note_lines", "credit_note_id", issued, line);
        });
  }

  private String copyNote(long running, Map<String, String> changes) {
    var values = new HashMap<String, String>();
    values.put("id", "uuidv7()");
    values.put("invoice_id", "'" + standing + "'::uuid");
    values.put("sequence_number", String.valueOf(running));
    values.put("number", "'CN/%s/%06d'".formatted(year.inShort(), running));
    values.putAll(changes);
    return invoicing.copyRow("credit_notes", "id", issued, values);
  }
}
