package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.KARNATAKA;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.fee;
import static com.polluxkart.invoice.internal.Invoicing.goods;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.numbers;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfBoth;
import static com.polluxkart.invoice.internal.Invoicing.twoYearsOfBoth;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.Invoicing.phoneLine;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.invoice.Gstr1Zip;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.internal.gstr1.Period;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The numbers for the accountant's return GSTR-1, downloaded as an admin's browser does it (#158), from invoices,
 * credit notes and delivery challans (#434) that the shop's own code issued. An export holds everything of its months,
 * so each test has a financial year of its own for every series. The ids are those of the test plans.
 */
@IntegrationTest
class Gstr1ExportTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Invoicing invoicing;
  private @Nullable FinancialYear own;
  private Person admin;

  @BeforeEach
  void anAdminOfAShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
    admin = people.admin(port);
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** E1: the last moment of a month in India, and the first one of the next, for both kinds of document. */
  @Test
  void aMonthEndsAtMidnightInIndia() {
    Instant may = midnight(5);
    IssuedInvoice toTakeBack = invoicing.at(midnight(4)).issue(phone());
    IssuedInvoice another = invoicing.at(midnight(4).plusSeconds(1)).issue(phone());
    IssuedInvoice lastOfApril = invoicing.at(may.minusMillis(1)).issue(phone());
    IssuedInvoice firstOfMay = invoicing.at(may).issue(phone());
    IssuedInvoice lastOfMay = invoicing.at(midnight(6).minusMillis(1)).issue(phone());
    invoicing.at(midnight(6)).issue(phone());
    IssuedCreditNote noteOfApril = takeBack(toTakeBack, may.minusMillis(1));
    IssuedCreditNote noteOfMay = takeBack(another, may);

    assertThat(numbersIn(export(4, "MONTH")))
        .containsExactly(toTakeBack.number(), another.number(), lastOfApril.number(), noteOfApril.number());
    assertThat(numbersIn(export(5, "MONTH")))
        .containsExactly(firstOfMay.number(), lastOfMay.number(), noteOfMay.number());
    assertThat(export(5, "MONTH").rowsOf("docs.csv"))
        .extracting(Map::values)
        .extracting(List::copyOf)
        .containsExactly(
            List.of("Invoices for outward supply", firstOfMay.number(), lastOfMay.number(), "2", "0"),
            List.of("Credit Note", noteOfMay.number(), noteOfMay.number(), "1", "0"));
  }

  /** E2: the same for a quarter, whichever of its months was asked for. */
  @Test
  void aQuarterEndsAtMidnightInIndia() {
    String first = invoicing.at(midnight(4)).issue(phone()).number();
    String middle = invoicing.at(midnight(5).plusSeconds(1)).issue(phone()).number();
    String last = invoicing.at(midnight(7).minusMillis(1)).issue(phone()).number();
    String next = invoicing.at(midnight(7)).issue(phone()).number();

    for (int month = 4; month <= 6; month++) {
      assertThat(numbersIn(export(month, "QUARTER"))).as("month " + month).containsExactly(first, middle, last);
    }
    assertThat(numbersIn(export(7, "QUARTER"))).containsExactly(next);
    assertThat(numbersIn(Gstr1Zip.of(admin, YearMonth.of(year().begins(), 3).toString(), "QUARTER")))
        .as("the quarter before, of another financial year")
        .isEmpty();
  }

  /** E3: every sum is the database's own: invoices minus credit notes, tax by tax, and so is every table. */
  @Test
  void theSumsAreThoseOfTheInvoicesMinusTheCreditNotes() {
    IssuedInvoice large = invoicing.at(day(4, 2)).issue(asked(UP, KARNATAKA, phoneLine(UP, KARNATAKA)));
    IssuedInvoice mixed = invoicing.at(day(4, 3)).issue(twoRatesWithACouponAndFees());
    IssuedInvoice small = invoicing.at(day(4, 4)).issue(smallPhoneAtHome());
    invoicing.at(day(5, 1)).issue(phone());
    invoicing.at(day(5, 2)).issue(asked(UP, KARNATAKA, phoneLine(UP, KARNATAKA)));
    takeBack(large, day(5, 3));
    takeBack(mixed, day(5, 4));
    takeBack(small, day(5, 5));

    for (Gstr1Zip zip : List.of(export(4, "MONTH"), export(5, "MONTH"), export(4, "QUARTER"))) {
      Map<String, String> issued = summaryOf(zip, "Invoices minus credit notes");
      Map<String, String> tables = summaryOf(zip, "Tables 5 and 7 and 9B together");
      assertThat(without(tables, "Sum")).isEqualTo(without(issued, "Sum"));
      assertThat(without(summaryOf(zip, "Table 12 - hsn"), "Sum")).isEqualTo(without(issued, "Sum"));
      // The official tables, added up as the accountant would.
      long taxable =
          zip.sum("b2cl.csv", "Taxable Value") + zip.sum("b2cs.csv", "Taxable Value") - zip.sum("cdnur.csv", "Taxable Value");
      assertThat(taxable)
          .isEqualTo(zip.sum("hsn(b2c).csv", "Taxable Value"))
          .isEqualTo(zip.sum("documents.csv", "Taxable Value"))
          .isEqualTo(Gstr1Zip.paise(issued.get("Taxable Value")));
    }
    Gstr1Zip april = export(4, "MONTH");
    Gstr1Zip may = export(5, "MONTH");
    assertThat(summaryInPaise(april)).isEqualTo(inTheDatabase(midnight(4), midnight(5)));
    assertThat(summaryInPaise(may)).isEqualTo(inTheDatabase(midnight(5), midnight(6)));
    assertThat(summaryInPaise(export(4, "QUARTER"))).isEqualTo(inTheDatabase(midnight(4), midnight(7)));
    assertThat(may.column("cdnur.csv", "Taxable Value")).as("over the large sale of April").containsExactly("100000.00");
    assertThat(may.rowsOf("b2cs.csv"))
        .as("more came back from Karnataka than was sold there, apart from the large sale")
        .filteredOn(row -> row.get("Place Of Supply").equals("29-Karnataka"))
        .extracting(row -> row.get("Rate"), row -> row.get("Taxable Value"))
        .containsExactly(
            tuple("5.00", "-413.96"),
            tuple("18.00", "-2256.22"));
  }

  /** E4: the limit of the running shop is ₹1 lakh, and a sale of exactly that is not listed by itself. */
  @Test
  void aSaleAboveOneLakhToAnotherStateIsListedByItself() {
    invoicing
        .at(day(4, 2))
        .issue(asked(UP, KARNATAKA, goods("Galaxy S26", 1800, 1_00_000_00, 1, 0, 84_745_76, 0, 0, 15_254_24)));
    IssuedInvoice above =
        invoicing
            .at(day(4, 3))
            .issue(asked(UP, KARNATAKA, goods("Galaxy S26", 1800, 1_00_000_01, 1, 0, 84_745_77, 0, 0, 15_254_24)));
    invoicing.at(day(4, 4)).issue(phone());

    Gstr1Zip zip = export(4, "MONTH");

    assertThat(zip.column("b2cl.csv", "Invoice Number")).containsExactly(above.number());
    assertThat(zip.column("b2cl.csv", "Invoice Value")).containsExactly("100000.01");
    assertThat(zip.column("b2cs.csv", "Place Of Supply")).containsExactly("09-Uttar Pradesh", "29-Karnataka");
  }

  /** E5: what the browser gets: a file with a name, kept nowhere, and nothing about a person or typed by one. */
  @Test
  void theFileNamesNoPersonAndNoProduct() {
    invoicing.at(day(4, 2)).issue(asked(UP, KARNATAKA, phoneLine(UP, KARNATAKA)));

    byte[] zip =
        admin
            .browser()
            .downloadWith(Gstr1Zip.ADDRESS, Map.of("month", month(4), "span", "QUARTER"));

    assertThat(admin.browser().headerOfLastAnswer("Content-Type")).containsExactly("application/zip");
    assertThat(admin.browser().headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"gstr-1-%s-to-%s.zip\"".formatted(month(4), month(6)));
    assertThat(admin.browser().headerOfLastAnswer("Cache-Control")).allMatch(value -> value.contains("no-store"));
    Map<String, String> files = Gstr1Zip.unzipped(zip).files();
    assertThat(files).hasSize(8);
    files.forEach(
        (name, text) ->
            assertThat(text)
                .as(name)
                .doesNotContain("Priya", "Lotus", "Baner", "Somewhere", "411045", "Galaxy", "Samsung", "PK2612-00042"));
    assertThat(files.get("read-me.txt")).contains("GSTIN: " + TaxSettingsPage.GSTIN_OF_UP);
  }

  /** E6: each export leaves one entry with its months, and an export that was refused leaves none. */
  @Test
  void eachExportIsWrittenDownOnce() {
    export(4, "MONTH");
    admin.browser().post(Gstr1Zip.ADDRESS, Map.of("month", "2026-13", "span", "MONTH"));
    export(4, "QUARTER");

    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    database.queryForList(
                        """
                        SELECT action || ' ' || coalesce(subject, 'no subject') || ' ' || changes::text
                          FROM audit.audit_log WHERE actor = 'ADMIN' AND actor_id = ? ORDER BY happened_at
                        """,
                        String.class,
                        admin.id()),
                found -> found.size() >= 2);

    assertThat(entries).hasSize(2).allMatch(entry -> entry.startsWith("GSTR1_EXPORTED no subject "));
    assertThat(entries.getFirst()).contains("EXPORTED_PERIOD", "\"" + month(4) + "\"");
    assertThat(entries.getLast()).contains("EXPORTED_PERIOD", "\"" + month(4) + " to " + month(6) + "\"");
  }

  /**
   * E7: as many questions to the database for one invoice as for many. One reads the invoices and the credit notes,
   * and one the delivery challans (#434), in one transaction that sees the database as it stood at one moment.
   */
  @Test
  void anExportTakesTwoQueriesWhateverItsSize() {
    invoicing.at(day(4, 2)).issue(phone());
    long few = statements.causedBy(() -> export(4, "MONTH"), "invoice");
    for (int i = 0; i < 6; i++) {
      takeBack(invoicing.at(day(4, 3)).issue(twoRatesWithACouponAndFees()), day(4, 4));
      invoicing.challansAt(day(4, 5)).issue(invoicing.at(day(4, 3)).issue(phone()).order());
    }

    assertThat(statements.causedBy(() -> export(4, "MONTH"), "invoice")).isEqualTo(few).isEqualTo(2);
  }

  /** E8 */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"month\":\"2026-13\",\"span\":\"MONTH\"}",
        "{\"month\":\"2026-00\",\"span\":\"MONTH\"}",
        "{\"month\":\"1999-12\",\"span\":\"MONTH\"}",
        "{\"month\":\"2100-01\",\"span\":\"QUARTER\"}",
        "{\"month\":\"2026-1\",\"span\":\"MONTH\"}",
        "{\"month\":\"2026-12-01\",\"span\":\"MONTH\"}",
        "{\"month\":\"\",\"span\":\"MONTH\"}",
        "{\"month\":null,\"span\":\"MONTH\"}",
        "{\"span\":\"MONTH\"}",
        "{\"month\":\"2026-12\"}",
        "{\"month\":\"2026-12\",\"span\":null}",
      })
  void anotherPeriodIsRefused(String body) {
    Browser.Answer refused = admin.browser().call("POST", Gstr1Zip.ADDRESS, body);

    assertThat(refused.status()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("validation_failed");
  }

  /** E8: the first and the last month that a period can name, and a span that nobody knows. */
  @Test
  void theFirstAndTheLastMonthAreAllowed() {
    for (String month : List.of("2000-01", "2099-12")) {
      assertThat(Gstr1Zip.of(admin, month, "QUARTER").files()).as(month).hasSize(8);
    }
    Browser.Answer refused =
        admin.browser().call("POST", Gstr1Zip.ADDRESS, "{\"month\":\"2026-12\",\"span\":\"YEAR\"}");
    assertThat(refused.status()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("malformed_body");
  }

  /** E9: only an admin with a code, and only from our own pages. The sweep of every address checks the same. */
  @Test
  void onlyAdminsExport() {
    Map<String, String> body = Map.of("month", month(4), "span", "MONTH");

    assertThat(new Browser(port).post(Gstr1Zip.ADDRESS, body).status()).isEqualTo(401);
    assertThat(people.shopper(port).browser().post(Gstr1Zip.ADDRESS, body).status()).isEqualTo(403);
    Browser.Answer withoutCode = people.adminWithoutCode(port).browser().post(Gstr1Zip.ADDRESS, body);
    assertThat(withoutCode.status()).isEqualTo(403);
    assertThat(withoutCode.code()).isEqualTo("totp_required");
    assertThat(admin.browser().post(Gstr1Zip.ADDRESS, body).status()).as("the admin may").isEqualTo(200);
    assertThat(admin.browser().get(Gstr1Zip.ADDRESS).status()).as("no link starts one").isEqualTo(405);
    Browser.Answer fromElsewhere = admin.browser().withoutCsrfCookie().post(Gstr1Zip.ADDRESS, body);
    assertThat(fromElsewhere.status()).isEqualTo(403);
    assertThat(fromElsewhere.code()).isEqualTo("csrf_invalid");
  }

  /** E10: a shop that moved in the middle of a month. A credit note belongs to the GSTIN of its invoice. */
  @Test
  void aShopThatMovedGetsAFolderForEachGstin() {
    IssuedInvoice before = invoicing.at(day(4, 2)).issue(phone());
    invoicing.complete(inBengaluru("PK"));
    IssuedInvoice after = invoicing.at(day(4, 20)).issue(asked(KARNATAKA, KARNATAKA, phoneLine(KARNATAKA, KARNATAKA)));
    IssuedCreditNote note = takeBack(before, day(4, 21));

    Gstr1Zip zip = export(4, "MONTH");

    assertThat(zip.files()).hasSize(16);
    assertThat(zip.column(TaxSettingsPage.GSTIN_OF_UP + "/documents.csv", "Number"))
        .containsExactly(before.number(), note.number());
    assertThat(zip.column(TaxSettingsPage.GSTIN_OF_KARNATAKA + "/documents.csv", "Number"))
        .containsExactly(after.number());
    assertThat(zip.column(TaxSettingsPage.GSTIN_OF_KARNATAKA + "/b2cs.csv", "Place Of Supply"))
        .containsExactly("29-Karnataka");
  }

  /** E13: until 30 November after the financial year of the sale, a credit note counts. After it, it is in no table. */
  @Test
  void aCreditNoteAfterTheDeadlineOfTheLawIsMarkedAndCountsNowhere() {
    // The deadline is in the next financial year, so this test needs that one for itself too.
    FinancialYear[] years = twoYearsOfBoth();
    own = years[0];
    var next = years[1];
    IssuedInvoice inTime = invoicing.at(day(4, 2)).issue(phone());
    IssuedInvoice tooLate = invoicing.at(day(12, 2)).issue(phone());
    assertThat(next.begins()).isEqualTo(year().begins() + 1);
    Instant december = LocalDate.of(next.begins(), 12, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
    IssuedCreditNote counted = takeBack(inTime, december.minusMillis(1));
    IssuedCreditNote late = takeBack(tooLate, december);

    Gstr1Zip zip = Gstr1Zip.of(admin, YearMonth.of(next.begins(), 12).toString(), "QUARTER");

    assertThat(zip.rowsOf("documents.csv"))
        .extracting(
            row -> row.get("Number"),
            row -> row.get("Invoice Taken Back"),
            row -> row.get("Date Of That Invoice"),
            row -> row.get("Table"))
        .containsExactly(
            tuple(counted.number(), inTime.number(), "02-Apr-" + year().begins(), "b2cs"),
            tuple(late.number(), tooLate.number(), "02-Dec-" + year().begins(), "late"));
    assertThat(summaryOf(zip, "Late credit notes - in no table")).containsEntry("Value", "-118000.00");
    assertThat(zip.column("b2cs.csv", "Taxable Value")).containsExactly("-100000.00");
    assertThat(zip.column("hsn(b2c).csv", "Taxable Value")).containsExactly("-100000.00");
  }

  /** E11: an invoice that does not add up, as only a mistake below the shop's rules could leave one: no file, no entry. */
  @Test
  void anInvoiceThatDoesNotAddUpStopsTheExport() {
    IssuedInvoice issued = invoicing.at(day(4, 2)).issue(phone());
    Gstr1Exports exports = shop.getBean(Gstr1Exports.class);
    var who = new UserId(admin.id());
    Period april = Period.of(YearMonth.of(year().begins(), 4), Period.Span.MONTH);
    assertThat(exports.export(who, april).zip()).isNotEmpty();
    int entries = entriesToWrite();

    // The database checks it when the transaction ends, and this one is taken back before.
    String refused =
        invoicing.refusal(
            () -> {
              copyWithOnePaisaMore(issued);
              assertThatThrownBy(() -> exports.export(who, april))
                  .isInstanceOf(IllegalStateException.class)
                  .hasMessageContaining("do not add up");
              assertThat(entriesToWrite()).isEqualTo(entries);
            });

    assertThat(refused).contains("invoices_add_up");
  }

  /** E12: the reading finds credit notes and challans by their day, and does not go through all of them. */
  @Test
  void everySeriesHasAnIndexByDay() {
    assertThat(
            database.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'invoice' AND indexdef LIKE '%(issued_at)%'",
                String.class))
        .containsExactlyInAnyOrder("invoices_by_day", "credit_notes_by_day", "challans_by_day");
  }

  /**
   * X1 of #434: the delivery challans that the shop's own code issued stand in table 13 with their count, in a row of
   * their own in the summary, and in no table of sales.
   */
  @Test
  void theChallansOfThePeriodStandInTableThirteen() {
    IssuedInvoice phone = invoicing.at(day(4, 2)).issue(phone());
    IssuedInvoice mixed = invoicing.at(day(4, 3)).issue(twoRatesWithACouponAndFees());
    invoicing.at(day(4, 4)).issue(smallPhoneAtHome());
    IssuedChallan first = invoicing.challansAt(day(4, 10)).issue(phone.order());
    IssuedChallan second = invoicing.challansAt(day(4, 11)).issue(mixed.order());
    IssuedChallan ofMay = invoicing.challansAt(day(5, 1)).issue(invoicing.at(day(4, 20)).issue(phone()).order());

    Gstr1Zip april = export(4, "MONTH");

    assertThat(april.rowsOf("docs.csv"))
        .extracting(Map::values)
        .extracting(List::copyOf)
        .last()
        .isEqualTo(
            List.of(
                "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)",
                first.number(),
                second.number(),
                "2",
                "0"));
    assertThat(without(summaryOf(april, "Delivery challans - only in table 13"), "Sum"))
        .containsExactly(
            entry("Documents", "2"),
            entry("Value", "102585.55"),
            entry("Taxable Value", "102585.55"),
            entry("Integrated Tax Amount", "0.00"),
            entry("Central Tax Amount", "0.00"),
            entry("State/UT Tax Amount", "0.00"));
    assertThat(summaryInPaise(april)).as("the sales").isEqualTo(inTheDatabase(midnight(4), midnight(5)));
    april
        .files()
        .forEach(
            (name, text) -> {
              if (!name.equals("docs.csv")) {
                assertThat(text).as(name).doesNotContain("DC/");
              }
            });
    assertThat(export(5, "MONTH").column("docs.csv", "Sr. No. From")).contains(ofMay.number());
    assertThat(ofMay.number()).isEqualTo(numbers("DC", year(), 3).getLast());
  }

  /**
   * X2 of #434: the challans are read at the moment of the invoices. A challan that another admin's replacement issues
   * between the two queries of an export is not in it, because both see the database as the first one saw it.
   */
  @Test
  void aChallanIssuedDuringAnExportIsNotInIt() {
    IssuedInvoice phone = invoicing.at(day(4, 2)).issue(phone());
    IssuedInvoice mixed = invoicing.at(day(4, 3)).issue(twoRatesWithACouponAndFees());
    IssuedChallan before = invoicing.challansAt(day(4, 10)).issue(phone.order());
    List<IssuedChallan> during = new ArrayList<>();

    Gstr1Zip[] april = new Gstr1Zip[1];
    boolean between =
        statements.between(
            "SELECT seller_gstin, number, sequence_number, issued_at, taxable_paise",
            () ->
                during.add(
                    CompletableFuture.supplyAsync(
                            () -> invoicing.challansAt(day(4, 11)).issue(mixed.order()))
                        .join()),
            () -> april[0] = export(4, "MONTH"));

    assertThat(between).as("the challan was issued between the two queries").isTrue();
    assertThat(during).singleElement().extracting(IssuedChallan::number).isNotEqualTo(before.number());
    assertThat(april[0].rowsOf("docs.csv"))
        .extracting(Map::values)
        .extracting(List::copyOf)
        .last()
        .isEqualTo(
            List.of(
                "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)",
                before.number(),
                before.number(),
                "1",
                "0"));
    assertThat(export(4, "MONTH").column("docs.csv", "Sr. No. To")).contains(during.getFirst().number());
  }

  /** Taken when a test first needs it, because there are not many of them. */
  private FinancialYear year() {
    if (own == null) {
      own = ownYearOfBoth();
    }
    return own;
  }

  private int entriesToWrite() {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE serialized_event LIKE ?",
        Integer.class,
        "%GSTR1_EXPORTED%" + admin.id() + "%");
  }

  private void copyWithOnePaisaMore(IssuedInvoice issued) {
    var changes = new HashMap<String, String>();
    changes.put("id", "uuidv7()");
    changes.put("order_id", "gen_random_uuid()");
    changes.put("sequence_number", "2");
    changes.put("number", "'PK/%s/000002'".formatted(year().inShort()));
    changes.put("total_paise", "total_paise + 1");
    changes.put("taxable_paise", "taxable_paise + 1");
    var invoiceId = invoicing.invoiceOf(issued.order());
    String copy = invoicing.copyRow("invoices", "id", invoiceId, changes);
    invoicing.copyRow("invoice_lines", "invoice_id", invoiceId, Map.of("invoice_id", "'" + copy + "'::uuid"));
  }

  /** ₹2,998 of goods with two rates after a coupon of ₹500, with both fees, to Karnataka. */
  private static IssueInvoice twoRatesWithACouponAndFees() {
    return asked(
        UP,
        KARNATAKA,
        goods("Earbuds", 1800, 2999_00, 1, 428_67, 2178_25, 0, 0, 392_08),
        goods("Cable", 500, 249_50, 2, 71_33, 407_30, 0, 0, 20_37),
        fee(Kind.DELIVERY_FEE, 1800, 42_01, 35_60, 0, 0, 6_41),
        fee(Kind.DELIVERY_FEE, 500, 6_99, 6_66, 0, 0, 33),
        fee(Kind.CASH_FEE, 1800, 50_00, 42_37, 0, 0, 7_63));
  }

  /** ₹999 with an odd paisa of GST. */
  private static IssueInvoice smallPhoneAtHome() {
    return asked(UP, UP, goods("Charger", 1800, 999_00, 1, 0, 846_61, 76_20, 76_19, 0));
  }

  private IssuedCreditNote takeBack(IssuedInvoice issued, Instant moment) {
    return invoicing.creditNotesAt(moment).issue(issued.order(), CreditNoteReason.SENT_BACK);
  }

  /** The value, the taxable value, the IGST, the CGST and the SGST of everything issued from one moment to another. */
  private List<Long> inTheDatabase(Instant since, Instant until) {
    return Stream.of("total_paise", "taxable_paise", "igst_paise", "cgst_paise", "sgst_paise")
        .map(column -> sumOf(column, "invoices", since, until) - sumOf(column, "credit_notes", since, until))
        .toList();
  }

  private long sumOf(String column, String table, Instant since, Instant until) {
    return database.queryForObject(
        "SELECT coalesce(sum(%s), 0) FROM invoice.%s WHERE issued_at >= ? AND issued_at < ?".formatted(column, table),
        Long.class,
        Timestamp.from(since),
        Timestamp.from(until));
  }

  private static List<Long> summaryInPaise(Gstr1Zip zip) {
    return without(without(summaryOf(zip, "Invoices minus credit notes"), "Sum"), "Documents").values().stream()
        .map(Gstr1Zip::paise)
        .toList();
  }

  private static Map<String, String> summaryOf(Gstr1Zip zip, String what) {
    return zip.rowsOf("summary.csv").stream().filter(row -> row.get("Sum").equals(what)).findFirst().orElseThrow();
  }

  private static Map<String, String> without(Map<String, String> row, String heading) {
    var rest = new LinkedHashMap<>(row);
    rest.remove(heading);
    return rest;
  }

  private static List<String> numbersIn(Gstr1Zip zip) {
    return zip.column("documents.csv", "Number");
  }

  private Gstr1Zip export(int month, String span) {
    return Gstr1Zip.of(admin, month(month), span);
  }

  /** Such as 2012-04, for a month from April to December. */
  private String month(int month) {
    return YearMonth.of(year().begins(), month).toString();
  }

  /** In India, at the start of a month from April to December. */
  private Instant midnight(int month) {
    return LocalDate.of(year().begins(), month, 1).atStartOfDay(FinancialYear.INDIA).toInstant();
  }

  /** Noon in India. */
  private Instant day(int month, int day) {
    return LocalDate.of(year().begins(), month, day).atTime(12, 0).atZone(FinancialYear.INDIA).toInstant();
  }
}
