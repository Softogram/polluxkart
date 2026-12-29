package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.LONG_AGO;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfChallans;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.Invoicing.phoneLine;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.shared.OrderId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
 * What the database refuses, whatever the code of the shop does: a gap, a second challan for an invoice, one that does
 * not carry the goods of its invoice, one for an invoice that was taken back, and any change (#434). The ids are those
 * of the test plan, docs/design/test/issue-434-delivery-challan.md.
 */
@IntegrationTest
class ChallanRulesTest {

  private static final List<String> LINE =
      List.of("challan_id", "position", "name", "brand", "choices", "hsn_code", "quantity", "taxable_paise");

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;

  private Invoicing invoicing;
  private FinancialYear year;

  /** The order whose goods were sent again. */
  private OrderId sentAgain;

  /** The challan number 1 of its year, with the phone at position 1 and the cable at 2. */
  private UUID issued;

  /** An invoice like the first, with no challan yet. */
  private UUID standing;

  @BeforeEach
  void aChallanAndAnInvoiceWithout() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
    year = ownYearOfChallans();
    sentAgain = invoicing.at(dayOf(LONG_AGO, 1)).issue(phoneCableAndFee()).order();
    invoicing.challansAt(dayOf(year, 1)).issue(sentAgain);
    issued = invoicing.challanOf(sentAgain);
    standing = invoicing.invoiceOf(invoicing.at(dayOf(LONG_AGO, 1)).issue(phoneCableAndFee()).order());
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** A phone and a cable at positions 1 and 2, and a delivery fee at 3. */
  private static IssueInvoice phoneCableAndFee() {
    return asked(
        UP,
        UP,
        phoneLine(UP, UP),
        goods("USB-C cable", 500, 999_00, 1, 0, 951_43, 23_79, 23_78, 0),
        fee(Kind.DELIVERY_FEE, 1800, 49_00, 41_53, 3_74, 3_73, 0));
  }

  /** D1: the rights of the running shop. */
  @Test
  void theShopMayOnlyAddChallansAndReadThem() {
    assertThat(
            database.queryForList(
                """
                SELECT table_name || ': ' || string_agg(privilege_type, ', ' ORDER BY privilege_type)
                  FROM information_schema.table_privileges
                 WHERE grantee = 'pk_app' AND table_schema = 'invoice' AND table_name LIKE 'challan%'
                 GROUP BY table_name ORDER BY table_name
                """,
                String.class))
        .containsExactly(
            "challan_lines: INSERT, SELECT",
            "challan_pdfs: INSERT, SELECT",
            "challan_sequences: SELECT",
            "challans: INSERT, SELECT");
    for (String table : List.of("challans", "challan_lines", "challan_pdfs")) {
      assertThatThrownBy(() -> database.update("DELETE FROM invoice." + table))
          .as(table)
          .isInstanceOf(DataAccessException.class)
          .hasMessageContaining("permission denied");
    }
  }

  /** D2: also whoever owns the tables, such as a person who repairs something by hand. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE invoice.challans SET seller_city = 'Kanpur'",
        "DELETE FROM invoice.challans",
        "UPDATE invoice.challan_lines SET name = 'Something else'",
        "DELETE FROM invoice.challan_lines",
        "UPDATE invoice.challan_pdfs SET stored_at = now()",
        "DELETE FROM invoice.challan_pdfs",
      })
  void nobodyChangesOrDeletesAChallan(String change) {
    // So the table of the PDFs has a row to change.
    invoice.challanPdfOf(sentAgain);

    assertThat(TableOwner.tries(change)).contains("issued_stays");
  }

  /** D3: the copy with the next number is saved, so each refusal below has its own reason. */
  @Test
  void theNextNumberIsTaken() {
    assertThat(refusalOf(2, Map.of(), Map.of())).isEmpty();
    assertThat(invoicing.lastChallanCounted(year)).as("rolled back with its challan").isEqualTo(1);
  }

  /** D4: numbers other than the next one, and of another form. */
  @Test
  void anyOtherNumberIsRefused() {
    assertThat(refusalOf(3, Map.of(), Map.of())).contains("challans_no_gap");
    assertThat(refusalOf(1, Map.of(), Map.of())).contains("challans_number_once");
    for (String number :
        new String[] {
          "DC/" + year.inShort() + "/000003",
          "DC/26-27/000002",
          "DC/" + year.inShort() + "/0000002",
          "DC/" + year.inShort() + "/2",
          "PK/" + year.inShort() + "/000002",
          "CN/" + year.inShort() + "/000002",
          "dc/" + year.inShort() + "/000002",
        }) {
      assertThat(refusalOf(2, Map.of("number", "'" + number + "'"), Map.of()))
          .as(number)
          .contains("challans_number_fits_its_parts");
    }
    assertThat(refusalOf(10_000_000, Map.of(), Map.of())).contains("challans_number_length");
  }

  /** D5: the year is that of the day in India. */
  @Test
  void theYearFitsTheDay() {
    String midnight = "'%d-03-31 18:30:00+00'::timestamptz".formatted(year.begins() + 1);

    assertThat(refusalOf(2, Map.of("issued_at", midnight), Map.of())).contains("challans_year_fits_the_day");
    assertThat(refusalOf(2, Map.of("issued_at", midnight + " - interval '1 microsecond'"), Map.of())).isEmpty();
    assertThat(refusalOf(2, Map.of("issued_at", "'%d-03-31 18:29:59+00'".formatted(year.begins())), Map.of()))
        .contains("challans_year_fits_the_day");
  }

  /** D6 */
  @Test
  void anInvoiceHasOneChallanAtMost() {
    assertThat(refusalOf(2, Map.of("invoice_id", "invoice_id"), Map.of())).contains("challans_one_for_an_invoice");
  }

  /** D7: one paisa more in the value, and another value in each column of a line alone. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "position = position + 10", "name = 'Galaxy S25'", "brand = 'Boat'", "choices = 'White'", "hsn_code = NULL",
        "quantity = quantity + 1", "taxable_paise = taxable_paise + 1",
      })
  void eachLineIsAGoodOfTheInvoice(String change) {
    String[] parts = change.split(" = ", 2);
    assertThat(refusalOf(2, Map.of(), Map.of(parts[0], parts[1]))).contains("challans_carry_the_goods_of_the_invoice");
  }

  /** D7: the value is the sum of the goods, a fee does not travel, and no line of goods stays behind. */
  @Test
  void theChallanCarriesAllTheGoodsAndNothingElse() {
    assertThat(refusalOf(2, Map.of("taxable_paise", "taxable_paise + 1"), Map.of()))
        .contains("challans_carry_the_goods_of_the_invoice");
    assertThat(
            invoicing.refusal(
                () -> {
                  UUID copy = copyChallan(2, Map.of("taxable_paise", "taxable_paise + 4153"));
                  copyLine(copy, 1, Map.of());
                  copyLine(copy, 2, Map.of());
                  database.update("INSERT INTO invoice.challan_lines VALUES (?, 3, NULL, NULL, NULL, NULL, 1, 4153)", copy);
                }))
        .as("the delivery fee as a line, with its value")
        .contains("challans_carry_the_goods_of_the_invoice");
    assertThat(
            invoicing.refusal(
                () -> copyLine(copyChallan(2, Map.of("taxable_paise", "taxable_paise - 95143")), 1, Map.of())))
        .as("without the cable")
        .contains("challans_carry_the_goods_of_the_invoice");
  }

  /** D8: a challan without its lines, and a line that joins one of yesterday. */
  @Test
  void theLinesComeWithTheirChallan() {
    assertThat(invoicing.refusal(() -> copyChallan(2, Map.of()))).contains("challans_carry_the_goods_of_the_invoice");
    assertThat(invoicing.refusal(() -> copyLine(issued, 1, Map.of("position", "position + 10"))))
        .contains("challans_carry_the_goods_of_the_invoice");
  }

  /** D9: nothing is sent again before it was sold. Only this test tries a challan of the invoices' own year. */
  @Test
  void aChallanIsNotOlderThanItsInvoice() {
    String invoiced = "(SELECT issued_at FROM invoice.invoices WHERE id = '%s')".formatted(standing);
    var sameYear = new HashMap<>(Map.of("financial_year", String.valueOf(LONG_AGO.begins())));
    sameYear.put("number", "'DC/%s/000001'".formatted(LONG_AGO.inShort()));

    sameYear.put("issued_at", invoiced);
    assertThat(refusalOf(1, sameYear, Map.of())).as("at the same moment").isEmpty();
    sameYear.put("issued_at", invoiced + " - interval '1 microsecond'");
    assertThat(refusalOf(1, sameYear, Map.of())).contains("challans_after_the_invoice");
  }

  /** D10: an invoice that a credit note took back sold nothing any more, so nothing replaces its goods. */
  @Test
  void anInvoiceThatWasTakenBackGetsNoChallan() {
    var takenBack =
        new OrderId(database.queryForObject("SELECT order_id FROM invoice.invoices WHERE id = ?", UUID.class, standing));
    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(takenBack, CreditNoteReason.RETURNED);

    assertThat(refusalOf(2, Map.of(), Map.of())).contains("challans_of_a_standing_invoice");
  }

  /** D11: the series can never meet, because no invoice begins with DC. */
  @Test
  void noInvoiceBeginsAsAChallan() {
    assertThat(TableOwner.tries("UPDATE invoice.store_settings SET invoice_prefix = 'DC'"))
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
                            "number", "'DC' || substr(number, 3)"))))
        .contains("invoices_number_not_of_a_challan");
  }

  /**
   * Saves a copy of the challan over the invoice that stands, with another number and some other values, and copies of
   * its two lines, the first with some other values. It takes everything back.
   *
   * @return the refusal of the database, or an empty text
   */
  private String refusalOf(long running, Map<String, String> ofTheChallan, Map<String, String> ofTheFirstLine) {
    return invoicing.refusal(
        () -> {
          UUID copy = copyChallan(running, ofTheChallan);
          copyLine(copy, 1, ofTheFirstLine);
          copyLine(copy, 2, Map.of());
        });
  }

  private UUID copyChallan(long running, Map<String, String> changes) {
    var values = new HashMap<String, String>();
    values.put("id", "uuidv7()");
    values.put("invoice_id", "'" + standing + "'::uuid");
    values.put("sequence_number", String.valueOf(running));
    values.put("number", "'DC/%s/%06d'".formatted(year.inShort(), running));
    values.putAll(changes);
    return UUID.fromString(invoicing.copyRow("challans", "id", issued, values));
  }

  /** Copies the line at this position of the issued challan into another challan, with other values for some columns. */
  private void copyLine(UUID challan, int position, Map<String, String> changes) {
    String values =
        LINE.stream()
            .map(column -> column.equals("challan_id") ? "'" + challan + "'::uuid" : changes.getOrDefault(column, column))
            .collect(Collectors.joining(", "));
    database.update(
        "INSERT INTO invoice.challan_lines (%s) SELECT %s FROM invoice.challan_lines WHERE challan_id = ? AND position = ?"
            .formatted(String.join(", ", LINE), values),
        issued,
        position);
  }
}
