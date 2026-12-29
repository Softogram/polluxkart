package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.TaxSettingsPage.formWith;
import static com.polluxkart.invoice.TaxSettingsPage.save;
import static com.polluxkart.invoice.internal.Invoicing.KARNATAKA;
import static com.polluxkart.invoice.internal.Invoicing.UP;
import static com.polluxkart.invoice.internal.Invoicing.asked;
import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfChallans;
import static com.polluxkart.invoice.internal.Invoicing.ownYearOfCreditNotes;
import static com.polluxkart.invoice.internal.Invoicing.phone;
import static com.polluxkart.invoice.internal.Invoicing.phoneLine;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.shared.OrderId;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The list of issued invoices in admin, asked as an admin's browser asks it (#155), with their credit notes (#157) and
 * delivery challans (#434). The list sees every invoice of the shared test database, so each test names the days of a
 * financial year of its own. The ids are those of the test plans.
 */
@IntegrationTest
class AdminInvoicesTest {

  private static final String INVOICES = "/api/v1/admin/invoices";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;
  @Autowired private Statements statements;

  private Invoicing invoicing;
  private @Nullable FinancialYear year;
  private Browser admin;

  @BeforeEach
  void anAdminOfAShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
    admin = people.admin(port).browser();
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** L1: the newest first, each with the fields of the design, and no person. */
  @Test
  void theListNamesEachInvoiceAndNoPerson() {
    IssuedInvoice first = invoicing.at(dayOf(year(), 3)).issue(phone());
    IssuedInvoice second = invoicing.at(dayOf(year(), 4)).issue(asked(UP, KARNATAKA, phoneLine(UP, KARNATAKA)));

    JsonNode list = list(wholeYear());

    assertThat(list.propertyNames()).containsExactly("items", "page", "size", "totalItems", "totalPages");
    assertThat(numbersIn(list)).containsExactly(second.number(), first.number());
    assertThat(list.required("page").asInt()).isEqualTo(1);
    assertThat(list.required("size").asInt()).isEqualTo(50);
    assertThat(list.required("totalItems").asLong()).isEqualTo(2);
    assertThat(list.required("totalPages").asInt()).isEqualTo(1);
    assertThat(JSON.writeValueAsString(list.required("items").get(0)))
        .isEqualTo(
            ("{\"number\":\"%s\",\"issuedAt\":\"%s\",\"orderNumber\":\"PK2612-00042\","
                    + "\"placeOfSupply\":\"KARNATAKA\",\"totalPaise\":11800000,\"gstPaise\":1800000,\"creditNote\":null,"
                    + "\"challan\":null}")
                .formatted(second.number(), second.issuedAt()));
    assertThat(list.required("items").get(1).required("gstPaise").asLong()).as("CGST and SGST").isEqualTo(18_000_00L);
    assertThat(JSON.writeValueAsString(list)).doesNotContain("Priya", "Lotus", "Somewhere", "411045");
  }

  /** L2: a part of the number, in any letters, in which % and _ mean themselves. */
  @Test
  void anInvoiceIsFoundByAPartOfItsNumber() {
    Invoices invoices = invoicing.at(dayOf(year(), 3));
    String first = invoices.issue(phone()).number();
    String second = invoices.issue(phone()).number();

    assertThat(found(wholeYear() + "&number=" + encoded(second))).containsExactly(second);
    assertThat(found(wholeYear() + "&number=000001")).containsExactly(first);
    assertThat(found(wholeYear() + "&number=" + encoded(" pk/" + year().inShort() + " "))).containsExactly(second, first);
    assertThat(found("?number=" + encoded(first))).as("without a day").containsExactly(first);
    assertThat(found(wholeYear() + "&number=" + encoded("%"))).isEmpty();
    assertThat(found(wholeYear() + "&number=" + encoded("PK_"))).isEmpty();
    assertThat(found(wholeYear() + "&number=" + encoded("  "))).as("nothing typed in").hasSize(2);
  }

  /** L3: days in India, both counted in full. */
  @Test
  void theDaysAreThoseInIndia() {
    LocalDate day = LocalDate.of(year().begins(), 6, 15);
    Instant midnight = day.atStartOfDay(FinancialYear.INDIA).toInstant();
    String before = invoicing.at(midnight.minusMillis(1)).issue(phone()).number();
    String first = invoicing.at(midnight).issue(phone()).number();
    String last = invoicing.at(midnight.plusSeconds(86_400).minusMillis(1)).issue(phone()).number();
    String after = invoicing.at(midnight.plusSeconds(86_400)).issue(phone()).number();

    assertThat(found("?from=" + day + "&to=" + day)).containsExactly(last, first);
    assertThat(found("?from=" + day + "&to=" + day.plusDays(1))).containsExactly(after, last, first);
    assertThat(found("?from=" + day.minusDays(1) + "&to=" + day.minusDays(1))).containsExactly(before);
    assertThat(found("?from=" + day.plusDays(1) + "&to=" + day)).as("the wrong way round").isEmpty();
  }

  /** L4: each invoice stands on exactly one page, and one behind the last still counts them. */
  @Test
  void everyInvoiceStandsOnExactlyOnePage() {
    Invoices invoices = invoicing.at(dayOf(year(), 3));
    for (int i = 0; i < 5; i++) {
      invoices.issue(phone());
    }
    var newestFirst = new ArrayList<>(Invoicing.numbers("PK", year(), 5)).reversed();

    var pages = new ArrayList<String>();
    for (int page = 1; page <= 3; page++) {
      pages.addAll(found(wholeYear() + "&size=2&page=" + page));
    }
    assertThat(pages).containsExactlyElementsOf(newestFirst);
    JsonNode behind = list(wholeYear() + "&size=2&page=4");
    assertThat(behind.required("items")).isEmpty();
    assertThat(behind.required("totalItems").asLong()).isEqualTo(5);
    assertThat(behind.required("totalPages").asInt()).isEqualTo(3);
    JsonNode none = list(wholeYear() + "&number=999");
    assertThat(none.required("totalItems").asLong()).isZero();
    assertThat(none.required("totalPages").asInt()).isZero();
  }

  /** L5 */
  @Test
  void aPageTakesOneQuery() {
    Invoices invoices = invoicing.at(dayOf(year(), 3));
    invoices.issue(phone());
    invoices.issue(phone());

    assertThat(statements.causedBy(() -> list(wholeYear()), "invoice")).isEqualTo(1);
  }

  /** L6 */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "?page=0", "?page=10001", "?size=0", "?size=101", "?from=yesterday", "?to=2026-02-30",
        "?number=PK/26-27/00000000000001"
      })
  void anotherFilterIsRefused(String filter) {
    assertThat(admin.get(INVOICES + filter).status()).isEqualTo(400);
  }

  /** L7: only an admin with a code. The sweep of every address checks the same. */
  @Test
  void onlyAdminsSeeTheList() {
    assertThat(new Browser(port).get(INVOICES).status()).isEqualTo(401);
    assertThat(people.shopper(port).browser().get(INVOICES).status()).isEqualTo(403);
    assertThat(people.adminWithoutCode(port).browser().get(INVOICES).status()).isEqualTo(403);
  }

  /** L8: no address changes or deletes an invoice. */
  @Test
  void theListTakesNoOrders() {
    IssuedInvoice issued = invoicing.at(dayOf(year(), 3)).issue(phone());

    for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
      assertThat(admin.call(method, INVOICES, "{}").status()).as(method).isEqualTo(405);
      assertThat(admin.call(method, INVOICES + "/" + encoded(issued.number()), "{}").status())
          .as(method)
          .isBetween(400, 405);
    }
    assertThat(found(wholeYear())).containsExactly(issued.number());
  }

  /** A1 and A2 of #157: which credit note took an invoice back, when, why, and whether the law's deadline was over. */
  @Test
  void anInvoiceThatWasTakenBackNamesItsCreditNote() {
    var nextYear = new FinancialYear(Invoicing.LONG_AGO.begins() + 1);
    OrderId standing = invoicing.invoiced();
    IssuedCreditNote inTime =
        invoicing.creditNotesAt(dayOf(nextYear, 1)).issue(invoicing.invoiced(), CreditNoteReason.SENT_BACK);
    IssuedCreditNote late =
        invoicing.creditNotesAt(dayOf(nextYear, 300)).issue(invoicing.invoiced(), CreditNoteReason.RETURNED);

    // Found by the number of the credit note, in any letters.
    JsonNode found = list("?number=" + encoded(inTime.number().toLowerCase(Locale.ROOT)));
    assertThat(numbersIn(found)).containsExactly(inTime.invoice());
    assertThat(JSON.writeValueAsString(found.required("items").get(0).required("creditNote")))
        .isEqualTo(
            "{\"number\":\"%s\",\"issuedAt\":\"%s\",\"reason\":\"SENT_BACK\",\"late\":false}"
                .formatted(inTime.number(), inTime.issuedAt()));
    // Found by the number of the invoice, as before.
    JsonNode note = list("?number=" + encoded(late.invoice())).required("items").get(0).required("creditNote");
    assertThat(note.required("number").asString()).isEqualTo(late.number());
    assertThat(note.required("reason").asString()).isEqualTo("RETURNED");
    assertThat(note.required("late").asBoolean()).isTrue();

    String stands = invoice.invoicesOf(List.of(standing)).getFirst().number();
    assertThat(list("?number=" + encoded(stands)).required("items").get(0).required("creditNote").isNull()).isTrue();
    // Every page of the year of these invoices, because other tests of the shared database take invoices back too.
    assertThat(everyPageOf(yearOf(Invoicing.LONG_AGO) + "&size=100&number=CN"))
        .as("every invoice that was taken back, and no other")
        .contains(inTime.invoice(), late.invoice())
        .doesNotContain(stands);
    assertThat(JSON.writeValueAsString(found)).doesNotContain("Priya", "Lotus", "Somewhere", "411045");
  }

  /** L1 of #434: an invoice whose goods were sent again names its challan, by its number and moment, and no person. */
  @Test
  void anInvoiceWhoseGoodsWereSentAgainNamesItsChallan() {
    OrderId stands = invoicing.invoiced();
    OrderId takenBack = invoicing.invoiced();
    invoicing.creditNotesAt(dayOf(ownYearOfCreditNotes(), 1)).issue(takenBack, CreditNoteReason.RETURNED);
    IssuedChallan challan = invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(invoicing.invoiced());

    JsonNode found = list("?number=" + encoded(challan.number()));

    assertThat(numbersIn(found)).containsExactly(challan.invoice());
    JsonNode item = found.required("items").get(0);
    assertThat(JSON.writeValueAsString(item.required("challan")))
        .isEqualTo("{\"number\":\"%s\",\"issuedAt\":\"%s\"}".formatted(challan.number(), challan.issuedAt()));
    assertThat(item.required("creditNote").isNull()).isTrue();
    JsonNode standing = list("?number=" + encoded(numberOf(stands))).required("items").get(0);
    assertThat(standing.required("challan").isNull()).isTrue();
    JsonNode tookBack = list("?number=" + encoded(numberOf(takenBack))).required("items").get(0);
    assertThat(tookBack.required("challan").isNull()).isTrue();
    assertThat(tookBack.required("creditNote").isNull()).isFalse();
    assertThat(JSON.writeValueAsString(found)).doesNotContain("Priya", "Lotus", "Somewhere", "411045");
  }

  /** L2 of #434: DC finds every invoice with a challan and no other, and the whole number in any letters finds its own. */
  @Test
  void theInvoicesWithAChallanAreFoundByDc() {
    OrderId stands = invoicing.invoiced();
    IssuedChallan challan = invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(invoicing.invoiced());

    assertThat(found("?number=" + encoded(challan.number().toLowerCase(Locale.ROOT))))
        .containsExactly(challan.invoice());
    // Every page of the year of these invoices, because other tests of the shared database send goods again too.
    assertThat(everyPageOf(yearOf(Invoicing.LONG_AGO) + "&size=100&number=DC"))
        .as("every invoice whose goods were sent again, and no other")
        .contains(challan.invoice())
        .doesNotContain(numberOf(stands));
  }

  /** L3 of #434: an admin downloads the challan by its number, the same file that the order's challan has. */
  @Test
  void anAdminDownloadsAnyChallan() {
    IssuedChallan challan = invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(invoicing.invoiced());

    byte[] pdf = admin.download(INVOICES + "/" + challan.number() + "/pdf");

    assertThat(pdf).isEqualTo(Base64.getDecoder().decode(invoice.challanPdfOf(challan.order()).base64()));
    assertThat(admin.headerOfLastAnswer("Content-Type")).containsExactly("application/pdf");
    assertThat(admin.headerOfLastAnswer("Content-Disposition"))
        .containsExactly("attachment; filename=\"delivery-challan-" + challan.number().replace('/', '-') + ".pdf\"");
    Answer unknown = admin.get(INVOICES + "/DC/26-27/999999/pdf");
    assertThat(unknown.status()).isEqualTo(404);
    assertThat(unknown.code()).isEqualTo("challan_not_found");
  }

  /** L4 of #434: only an admin. The sweep of every address checks the same, because the address is the invoices' one. */
  @Test
  void onlyAdminsDownloadAChallanByItsNumber() {
    IssuedChallan challan = invoicing.challansAt(dayOf(ownYearOfChallans(), 1)).issue(invoicing.invoiced());
    String address = INVOICES + "/" + challan.number() + "/pdf";

    assertThat(new Browser(port).get(address).status()).isEqualTo(401);
    assertThat(people.shopper(port).browser().get(address).status()).isEqualTo(403);
  }

  private String numberOf(OrderId order) {
    return invoice.invoicesOf(List.of(order)).getFirst().number();
  }

  /** L9: the form of the tax settings, once this financial year has an invoice with the prefix PK. */
  @Test
  void theFormSaysThatThePrefixIsInUse() {
    // By the clock of the running shop, whose year every test shares. So its prefix is PK for all of them.
    IssueInvoice asked = phone();
    assertThat(invoice.issue(asked).number()).startsWith("PK/");

    Answer refused = save(admin, formWith("invoicePrefix", "AB"));

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("invoice_prefix_in_use");
    assertThat(database.queryForObject("SELECT invoice_prefix FROM invoice.store_settings", String.class)).isEqualTo("PK");
    assertThat(save(admin, formWith("legalName", "Example Traders and Sons")).status()).isEqualTo(204);
    assertThat(sellerOf(asked.order())).as("an issued invoice keeps its seller").isEqualTo("Example Traders");
  }

  private String sellerOf(OrderId order) {
    return database.queryForObject(
        "SELECT seller_legal_name FROM invoice.invoices WHERE order_id = ?", String.class, order.value());
  }

  private String wholeYear() {
    return yearOf(year());
  }

  /** Taken when a test first needs it: not every test does, and the years of invoices are few. */
  private FinancialYear year() {
    if (year == null) {
      year = ownYear();
    }
    return year;
  }

  private static String yearOf(FinancialYear year) {
    return "?from=%d-04-01&to=%d-03-31".formatted(year.begins(), year.begins() + 1);
  }

  /** The numbers on every page of a list, until a page has none. */
  private List<String> everyPageOf(String filter) {
    var numbers = new ArrayList<String>();
    for (int page = 1; ; page++) {
      List<String> onIt = found(filter + "&page=" + page);
      if (onIt.isEmpty()) {
        return numbers;
      }
      numbers.addAll(onIt);
    }
  }

  private List<String> found(String filter) {
    return numbersIn(list(filter));
  }

  private JsonNode list(String filter) {
    Answer answer = admin.get(INVOICES + filter);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<String> numbersIn(JsonNode list) {
    var numbers = new ArrayList<String>();
    list.required("items").forEach(item -> numbers.add(item.required("number").asString()));
    return numbers;
  }

  private static String encoded(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
