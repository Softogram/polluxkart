package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.IssueInvoice;
import java.util.HashMap;
import java.util.Map;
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
 * What the database refuses, whatever the code of the shop does: a gap, a second invoice, amounts that do not add up,
 * and any change of an invoice. The ids are those of the test plan.
 */
@IntegrationTest
class InvoiceRulesTest {

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Invoicing invoicing;
  private FinancialYear year;
  private IssueInvoice issued;

  /** The tables have one invoice, number 1 of its year. */
  @BeforeEach
  void anInvoice() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
    year = ownYear();
    issued = phone();
    invoicing.at(dayOf(year, 1)).issue(issued);
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** D1: the rights of the running shop. */
  @Test
  void theShopMayOnlyAddInvoicesAndReadThem() {
    assertThat(
            database.queryForList(
                """
                SELECT table_name || ': ' || string_agg(privilege_type, ', ' ORDER BY privilege_type)
                  FROM information_schema.table_privileges
                 WHERE grantee = 'pk_app' AND table_schema = 'invoice'
                   AND table_name IN ('signatures', 'invoices', 'invoice_lines', 'invoice_sequences', 'invoice_pdfs')
                 GROUP BY table_name ORDER BY table_name
                """,
                String.class))
        .containsExactly(
            "invoice_lines: INSERT, SELECT",
            "invoice_pdfs: INSERT, SELECT",
            "invoice_sequences: SELECT",
            "invoices: INSERT, SELECT",
            "signatures: INSERT, SELECT");
    assertThatThrownBy(() -> database.update("DELETE FROM invoice.invoices"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** D2: also whoever owns the tables, such as a person who repairs something by hand. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE invoice.invoices SET buyer_name = 'Somebody else'",
        "DELETE FROM invoice.invoices",
        "UPDATE invoice.invoice_lines SET name = 'Something else'",
        "DELETE FROM invoice.invoice_lines",
        "UPDATE invoice.signatures SET picture = picture",
        "DELETE FROM invoice.signatures",
      })
  void nobodyChangesOrDeletesAnInvoice(String change) {
    assertThat(TableOwner.tries(change)).contains("issued_stays");
  }

  /** D3: the copy with the next number is saved, so each refusal below has its own reason. */
  @Test
  void theNextNumberIsTaken() {
    assertThat(refusalOf(2, Map.of(), Map.of())).isEmpty();
    assertThat(invoicing.lastCounted(year)).as("rolled back with its invoice").isEqualTo(1);
  }

  /** D4: numbers other than the next one, and of another form. */
  @Test
  void anyOtherNumberIsRefused() {
    assertThat(refusalOf(3, Map.of(), Map.of())).contains("invoices_no_gap");
    assertThat(refusalOf(1, Map.of(), Map.of())).contains("invoices_number_once");
    assertThat(refusalOf(2, Map.of("number", "'AB/" + year.inShort() + "/000002'"), Map.of()))
        .contains("invoices_one_prefix_a_year");
    assertThat(refusalOf(2, Map.of("number", "'PK/" + year.inShort() + "/000003'"), Map.of()))
        .contains("invoices_number_fits_its_parts");
    assertThat(refusalOf(2, Map.of("number", "'PK/26-27/000002'"), Map.of()))
        .contains("invoices_number_fits_its_parts");
    assertThat(refusalOf(2, Map.of("number", "'PK/" + year.inShort() + "/0000002'"), Map.of()))
        .contains("invoices_number_fits_its_parts");
    assertThat(refusalOf(2, Map.of("number", "'PK/" + year.inShort() + "/2'"), Map.of()))
        .contains("invoices_number_fits_its_parts");
    assertThat(refusalOf(2, Map.of("number", "'pk/" + year.inShort() + "/000002'"), Map.of()))
        .contains("invoices_number_form");
    assertThat(refusalOf(1_000_000, Map.of("number", "'PKT/" + year.inShort() + "/1000000'"), Map.of()))
        .contains("invoices_number_length");
  }

  /** D5: the year is that of the day in India. */
  @Test
  void theYearFitsTheDay() {
    String midnight = "'%d-03-31 18:30:00+00'::timestamptz".formatted(year.begins() + 1);

    assertThat(refusalOf(2, Map.of("issued_at", midnight), Map.of())).contains("invoices_year_fits_the_day");
    assertThat(refusalOf(2, Map.of("issued_at", midnight + " - interval '1 microsecond'"), Map.of())).isEmpty();
    assertThat(refusalOf(2, Map.of("issued_at", "'%d-03-31 18:29:59+00'".formatted(year.begins())), Map.of()))
        .contains("invoices_year_fits_the_day");
  }

  /** D6 */
  @Test
  void anOrderHasOneInvoice() {
    assertThat(refusalOf(2, Map.of("order_id", "order_id"), Map.of())).contains("invoices_one_for_an_order");
  }

  /** D7: one paisa beside the lines, for each sum alone. The invoice itself adds up each time. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "discount_paise = discount_paise + 1",
        "total_paise = total_paise + 1; taxable_paise = taxable_paise + 1",
        "total_paise = total_paise + 1; cgst_paise = cgst_paise + 1",
        "total_paise = total_paise + 1; sgst_paise = sgst_paise + 1",
      })
  void theInvoiceAddsUpToItsLines(String changes) {
    assertThat(refusalOf(2, changed(changes), Map.of())).contains("invoices_add_up");
  }

  /** D7: the same for IGST, which only an invoice to another state has. */
  @Test
  void theIgstAddsUpToTheLinesToo() {
    String onlyIgst = "igst_paise = cgst_paise + sgst_paise; cgst_paise = 0; sgst_paise = 0";
    Map<String, String> line = changed(onlyIgst);

    assertThat(refusalOf(2, changed("place_of_supply = 'KARNATAKA'; " + onlyIgst), line)).isEmpty();
    assertThat(
            refusalOf(
                2,
                changed(
                    "place_of_supply = 'KARNATAKA'; total_paise = total_paise + 1;"
                        + " igst_paise = cgst_paise + sgst_paise + 1; cgst_paise = 0; sgst_paise = 0"),
                line))
        .contains("invoices_add_up");
  }

  /** D8: rules of the invoice alone, and of a line alone. */
  @Test
  void eachRowAddsUpToo() {
    assertThat(refusalOf(2, changed("total_paise = total_paise + 1"), Map.of())).contains("invoices_tax_adds_up");
    assertThat(refusalOf(2, changed("place_of_supply = 'KARNATAKA'"), Map.of())).contains("invoices_tax_fits_place");
    assertThat(refusalOf(2, changed("igst_paise = cgst_paise; cgst_paise = 0"), Map.of()))
        .contains("invoices_tax_fits_place");
    assertThat(refusalOf(2, Map.of(), changed("taxable_paise = taxable_paise + 1")))
        .contains("invoice_lines_tax_adds_up");
    assertThat(refusalOf(2, Map.of(), changed("quantity = 2"))).contains("invoice_lines_amount_adds_up");
    assertThat(refusalOf(2, Map.of(), changed("name = NULL"))).contains("invoice_lines_goods_are_named");
    assertThat(refusalOf(2, Map.of(), changed("kind = 'CASH_FEE'"))).contains("invoice_lines_goods_are_named");
    assertThat(refusalOf(2, Map.of(), changed("hsn_code = '851'"))).contains("invoice_lines_hsn_code_form");
    assertThat(refusalOf(2, Map.of(), changed("position = 2"))).as("a line is missing").contains("invoices_add_up");
  }

  /** D9: an invoice without lines, and a line that joins an invoice of yesterday. */
  @Test
  void theLinesComeWithTheirInvoice() {
    assertThat(invoicing.refusal(() -> copyInvoice(2, Map.of()))).contains("invoices_add_up");
    assertThat(
            invoicing.refusal(
                () ->
                    database.update(
                        """
                        INSERT INTO invoice.invoice_lines
                        SELECT invoice_id, 2, 'DELIVERY_FEE', NULL, NULL, NULL, NULL, 1800, 100, 1, 100, 0, 85, 8, 7, 0
                          FROM invoice.invoice_lines line JOIN invoice.invoices i ON i.id = line.invoice_id
                         WHERE i.order_id = ?
                        """,
                        issued.order().value())))
        .contains("invoices_add_up");
  }

  /** D10: a picture under a name that is not its own. */
  @Test
  void aSignatureIsNamedByItsPicture() {
    assertThat(
            invoicing.refusal(
                () ->
                    database.update(
                        "INSERT INTO invoice.signatures (sha256, picture) VALUES (repeat('a', 64), 'x'::bytea)")))
        .contains("signatures_named_by_their_picture");
  }

  /** "a = 1; b = 2" as the values of two columns. */
  private static Map<String, String> changed(String changes) {
    var values = new HashMap<String, String>();
    for (String change : changes.split("; ")) {
      String[] parts = change.split(" = ", 2);
      values.put(parts[0], parts[1]);
    }
    return values;
  }

  /**
   * Saves a copy of the invoice and its line, as the running shop could, with another number and some other values, and
   * takes it back.
   *
   * @return the refusal of the database, or an empty text
   */
  private String refusalOf(long running, Map<String, String> ofTheInvoice, Map<String, String> ofTheLine) {
    return invoicing.refusal(
        () -> {
          var line = new HashMap<>(Map.of("invoice_id", "'" + copyInvoice(running, ofTheInvoice) + "'::uuid"));
          line.putAll(ofTheLine);
          invoicing.copyRow("invoice_lines", "invoice_id", invoicing.invoiceOf(issued.order()), line);
        });
  }

  private String copyInvoice(long running, Map<String, String> changes) {
    var values = new HashMap<String, String>();
    values.put("id", "uuidv7()");
    values.put("order_id", "gen_random_uuid()");
    values.put("sequence_number", String.valueOf(running));
    values.put("number", "'PK/%s/%06d'".formatted(year.inShort(), running));
    values.putAll(changes);
    return invoicing.copyRow("invoices", "id", invoicing.invoiceOf(issued.order()), values);
  }
}
