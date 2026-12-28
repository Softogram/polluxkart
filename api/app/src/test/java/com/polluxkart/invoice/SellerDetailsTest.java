package com.polluxkart.invoice;

import static com.polluxkart.invoice.TaxSettingsPage.CONTACT;
import static com.polluxkart.invoice.TaxSettingsPage.GSTIN_OF_UP;
import static com.polluxkart.invoice.TaxSettingsPage.contact;
import static com.polluxkart.invoice.TaxSettingsPage.contactWith;
import static com.polluxkart.invoice.TaxSettingsPage.form;
import static com.polluxkart.invoice.TaxSettingsPage.formWith;
import static com.polluxkart.invoice.TaxSettingsPage.read;
import static com.polluxkart.invoice.TaxSettingsPage.save;
import static com.polluxkart.invoice.TaxSettingsPage.saveContact;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Photo;
import com.polluxkart.Statements;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who sells, as every page for shoppers shows it in its footer (#171): what admins type in, and what everybody reads
 * at {@code GET /api/v1/seller}. The ids are those of the test plan,
 * docs/design/test/issue-171-seller-details-footer.md. That the website hears of a change is in
 * {@code catalog.WebsiteNewsTest}.
 */
@IntegrationTest
class SellerDetailsTest {

  private static final String SELLER = "/api/v1/seller";
  private static final JsonMapper JSON = new JsonMapper();

  /** All of it, as the footer of a made-up shop in Lucknow shows it. */
  private static final String SHOWN =
      """
      {"seller": {
         "legalName": "Example Traders",
         "gstin": "%s",
         "address": {"line1": "1 Example Road", "line2": "Example Market", "city": "Lucknow", "pincode": "226001",
                     "state": "UTTAR_PRADESH"},
         "customerCare": {"email": "care@example.com", "phone": "9876543210"},
         "grievanceOfficer": {"name": "Asha Example", "designation": "Proprietor", "email": "care@example.com",
                              "phone": "9876543210"}}}
      """
          .formatted(GSTIN_OF_UP);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Person admin;
  private Browser browser;
  private Browser stranger;

  @BeforeEach
  void anAdminOfANewShop() {
    asANewShopHasThem();
    admin = people.admin(port);
    browser = admin.browser();
    stranger = new Browser(port);
  }

  @AfterEach
  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  /** S1. */
  @Test
  void aNewShopShowsNoSeller() {
    assertThat(seller(stranger)).isEqualTo(JSON.readTree("{\"seller\": null}"));

    JsonNode page = read(browser);
    for (String field : contact().keySet()) {
      assertThat(page.required("contact").required(field).isNull()).as(field).isTrue();
    }
    assertThat(page.required("shownOnPages").asBoolean()).isFalse();
  }

  /** S2: half a seller is no seller, also when the other half is there. */
  @Test
  void aPageShowsAllOfItOrNothing() {
    assertThat(save(browser, form()).status()).isEqualTo(204);
    assertThat(seller(stranger).required("seller").isNull()).as("the details alone").isTrue();
    assertThat(read(browser).required("shownOnPages").asBoolean()).isFalse();

    TaxSettingsPage.asANewShopHasThem(database);
    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);
    assertThat(seller(stranger).required("seller").isNull()).as("the contact alone").isTrue();
    assertThat(read(browser).required("shownOnPages").asBoolean()).isFalse();

    assertThat(save(browser, form()).status()).isEqualTo(204);
    assertThat(seller(stranger)).as("without a signature").isEqualTo(JSON.readTree(SHOWN));
    JsonNode page = read(browser);
    assertThat(page.required("shownOnPages").asBoolean()).isTrue();
    assertThat(page.required("complete").asBoolean()).as("an invoice still needs the signature").isFalse();
  }

  /** S3: exactly these fields, and never the prefix, the signature, a version or what is missing. */
  @Test
  void everybodyReadsOnlyWhatAPageShows() {
    TaxSettingsPage.complete(browser);
    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);

    String body = stranger.get(SELLER).body();

    assertThat(JSON.readTree(body)).isEqualTo(JSON.readTree(SHOWN));
    assertThat(body).doesNotContain("PK", "version", "sha256", "signature", "complete", "prefix");
  }

  /** S4: what an admin typed, read back from the table, from the page and in the history. */
  @Test
  void anAdminSavesTheContact() {
    long version = read(browser).required("contact").required("version").asLong();

    Answer answer = saveContact(browser, version, contact());

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    assertThat(database.queryForMap("SELECT * FROM invoice.store_contact"))
        .containsEntry("support_email", "care@example.com")
        .containsEntry("support_phone", "9876543210")
        .containsEntry("grievance_officer_name", "Asha Example")
        .containsEntry("grievance_officer_designation", "Proprietor")
        .containsEntry("version", version + 1);
    JsonNode page = read(browser).required("contact");
    contact().forEach((field, value) -> assertThat(page.required(field).asString()).as(field).isEqualTo(value));
    assertThat(page.required("version").asLong()).isEqualTo(version + 1);
    assertThat(historyOf(admin, 1))
        .containsExactly(
            "SELLER_CONTACT_CHANGED GRIEVANCE_OFFICER_DESIGNATION null->Proprietor"
                + ", GRIEVANCE_OFFICER_NAME null->Asha Example, SUPPORT_EMAIL null->care@example.com"
                + ", SUPPORT_PHONE null->9876543210");
  }

  /** S5: one entry for one save, with only what was different. */
  @Test
  void theHistoryHoldsOnlyWhatChanged() {
    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);

    assertThat(saveContact(browser, contactWith("supportPhone", "9123456780")).status()).isEqualTo(204);

    assertThat(historyOf(admin, 2).get(1)).isEqualTo("SELLER_CONTACT_CHANGED SUPPORT_PHONE 9876543210->9123456780");
  }

  /** S6: how people write a mobile number, and spaces at the ends. */
  @ParameterizedTest
  @ValueSource(strings = {"+91 98765 43210", "+919876543210", "09876543210", "98765-43210", " 9876543210 "})
  void whatWasTypedIsPutRight(String phone) {
    Map<String, Object> typed = contactWith("supportPhone", phone);
    typed.put("supportEmail", "  care@example.com ");
    typed.put("grievanceOfficerName", " Asha   Example ");

    Answer answer = saveContact(browser, typed);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode page = read(browser).required("contact");
    contact().forEach((field, value) -> assertThat(page.required(field).asString()).as(field).isEqualTo(value));
  }

  /** S7: also when it is typed in another way. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);
    JsonNode before = read(browser);

    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);
    assertThat(saveContact(browser, contactWith("supportPhone", "+91 98765 43210")).status()).isEqualTo(204);

    assertThat(read(browser)).isEqualTo(before);
    assertThat(historyOf(admin, 1)).hasSize(1);
  }

  /** S8: the second admin saw the same page, and must not undo what the first one saved. */
  @Test
  void twoAdminsWhoSawTheSameContactSaveOnce() throws Exception {
    long version = read(browser).required("contact").required("version").asLong();
    Person other = people.admin(port);

    List<Answer> answers =
        Browser.atOnce(
            () -> saveContact(browser, version, contactWith("grievanceOfficerName", "The First")),
            () -> saveContact(other.browser(), version, contactWith("grievanceOfficerName", "The Second")));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    boolean first = answers.get(0).status() == 204;
    assertThat(answers.get(first ? 1 : 0).code()).isEqualTo("concurrent_update");
    JsonNode page = read(browser).required("contact");
    assertThat(page.required("grievanceOfficerName").asString()).isEqualTo(first ? "The First" : "The Second");
    assertThat(page.required("version").asLong()).isEqualTo(version + 1);
    assertThat(historyOf(first ? other : admin, 0)).as("the refused save left nothing in the history").isEmpty();
  }

  /** S9. */
  @Test
  void aSaveWithAnOldVersionChangesNothing() {
    long version = read(browser).required("contact").required("version").asLong();
    assertThat(saveContact(browser, version, contact()).status()).isEqualTo(204);
    JsonNode before = read(browser);

    Answer late = saveContact(browser, version, contactWith("grievanceOfficerName", "Too Late"));

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    assertThat(read(browser)).isEqualTo(before);
    assertThat(browser.put(CONTACT, contact()).status()).as("without a version").isEqualTo(400);
  }

  /**
   * S10: each form has a version of its own. So the form of the details, which does not know the contact, never empties
   * it, and a save of one form never makes the other one look old.
   */
  @Test
  void theDetailsAndTheContactNeverGetInEachOthersWay() {
    JsonNode before = read(browser);
    long details = before.required("version").asLong();
    long reached = before.required("contact").required("version").asLong();

    assertThat(saveContact(browser, reached, contact()).status()).isEqualTo(204);
    assertThat(save(browser, details, form()).status()).as("the details' version is the same").isEqualTo(204);
    assertThat(save(browser, details + 1, formWith("city", "Kanpur")).status()).isEqualTo(204);
    assertThat(saveContact(browser, reached + 1, contactWith("supportPhone", "9123456780")).status())
        .as("the contact's version is the same")
        .isEqualTo(204);

    JsonNode after = read(browser);
    assertThat(after.required("city").asString()).isEqualTo("Kanpur");
    assertThat(after.required("contact").required("supportEmail").asString()).isEqualTo("care@example.com");
    assertThat(after.required("contact").required("supportPhone").asString()).isEqualTo("9123456780");
  }

  /** S11: nothing may be left out, and the refusal names the field. */
  @ParameterizedTest
  @ValueSource(strings = {"supportEmail", "supportPhone", "grievanceOfficerName", "grievanceOfficerDesignation"})
  void whatIsMissingIsNamed(String field) {
    JsonNode before = read(browser);

    assertRefusedAt(field, "required", saveContact(browser, contactWith(field, null)));
    assertRefusedAt(field, "required", saveContact(browser, contactWith(field, "   ")));

    assertThat(read(browser)).isEqualTo(before);
  }

  /** S12: each field alone. */
  @ParameterizedTest(name = "{0}: {1}")
  @CsvSource(
      delimiter = '|',
      value = {
        "supportEmail | care                  | invalid_format",
        "supportEmail | care@example          | invalid_format",
        "supportEmail | care at example.com   | invalid_format",
        "supportEmail | @example.com          | invalid_format",
        "supportPhone | 5876543210            | invalid_format",
        "supportPhone | 987654321             | invalid_format",
        "supportPhone | 98765432100           | invalid_format",
        "supportPhone | 0522 2345678          | invalid_format",
        "supportPhone | 1800 123 4567         | invalid_format",
        "supportPhone | 98765 4321O           | invalid_format",
      })
  void aFieldOfAnotherFormIsNamed(String field, String value, String code) {
    JsonNode before = read(browser);

    assertRefusedAt(field, code, saveContact(browser, contactWith(field, value)));

    assertThat(read(browser)).isEqualTo(before);
  }

  /** S13: as long as a page has room for, and not one character more. */
  @Test
  void aTextHasAnEnd() {
    String longest = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(61);
    assertThat(longest).hasSize(254);
    for (String field : List.of("grievanceOfficerName", "grievanceOfficerDesignation")) {
      assertThat(saveContact(browser, contactWith(field, "x".repeat(100))).status()).as(field).isEqualTo(204);
      assertRefusedAt(field, "invalid_length", saveContact(browser, contactWith(field, "x".repeat(101))));
      assertThat(read(browser).required("contact").required(field).asString()).hasSize(100);
    }
    assertThat(saveContact(browser, contactWith("supportEmail", longest)).status()).isEqualTo(204);
    assertRefusedAt("supportEmail", "invalid_length", saveContact(browser, contactWith("supportEmail", longest + "d")));
  }

  /** S14: everybody reads the seller and gets the same answer. Only an admin with a code changes the contact. */
  @Test
  void everybodyReadsTheSellerAndOnlyAnAdminChangesIt() {
    TaxSettingsPage.shownOnPages(browser);
    JsonNode before = read(browser);
    var visitors =
        Map.of(
            "unauthenticated", stranger,
            "forbidden", people.shopper(port).browser(),
            "totp_required", people.adminWithoutCode(port).browser());

    visitors.forEach(
        (code, visitor) -> {
          assertThat(seller(visitor)).as(code).isEqualTo(JSON.readTree(SHOWN));
          Answer change =
              saveContact(
                  visitor,
                  before.required("contact").required("version").asLong(),
                  contactWith("supportPhone", "9123456780"));
          assertThat(change.status()).as(code).isEqualTo(code.equals("unauthenticated") ? 401 : 403);
          assertThat(change.code()).isEqualTo(code);
        });

    assertThat(seller(browser)).as("an admin").isEqualTo(JSON.readTree(SHOWN));
    assertThat(read(browser)).isEqualTo(before);
  }

  /** S15: one question to the invoice schema, however much is typed in. */
  @Test
  void theSellerTakesOneQuery() {
    long empty = statements.causedBy(() -> seller(stranger), "invoice");
    TaxSettingsPage.shownOnPages(browser);

    long full = statements.causedBy(() -> seller(stranger), "invoice");

    assertThat(List.of(empty, full)).containsExactly(1L, 1L);
  }

  /** S16: one row, which the shop never adds to or takes away, and what the rules above say once more. */
  @Test
  void theDatabaseKeepsTheRulesToo() {
    assertThat(rightsOn("invoice.store_contact")).isEqualTo("SELECT UPDATE");
    assertThat(database.queryForObject("SELECT count(*) FROM invoice.store_contact", Long.class)).isEqualTo(1);
    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);

    assertBroken("id = false", "store_contact_one_row");
    assertBroken("support_email = 'care'", "store_contact_support_email_form");
    assertBroken("support_email = repeat('a', 64) || '@' || repeat('b', 63) || '.' || repeat('c', 63) || '.'"
        + " || repeat('d', 62)", "store_contact_support_email_form");
    assertBroken("support_phone = '5876543210'", "store_contact_support_phone_form");
    assertBroken("support_phone = '+919876543210'", "store_contact_support_phone_form");
    assertBroken("grievance_officer_name = ''", "store_contact_grievance_officer_name_length");
    assertBroken(
        "grievance_officer_designation = repeat('x', 101)", "store_contact_grievance_officer_designation_length");
    assertBroken("support_phone = NULL", "store_contact_all_or_none");
    assertBroken(
        "support_email = NULL, support_phone = NULL, grievance_officer_name = NULL", "store_contact_all_or_none");
  }

  /** S17: the contact is no part of an invoice, and a save of it leaves what an invoice needs as it was. */
  @Test
  void theContactIsNoPartOfTheInvoices() {
    TaxSettingsPage.complete(browser);
    JsonNode before = read(browser);

    assertThat(saveContact(browser, contact()).status()).isEqualTo(204);

    JsonNode after = read(browser);
    assertThat(after.required("complete")).isEqualTo(before.required("complete"));
    assertThat(after.required("version")).isEqualTo(before.required("version"));
    assertThat(after.required("signature")).isEqualTo(before.required("signature"));
    assertThat(upload(browser, after).status()).as("the signature's version is the same").isEqualTo(204);
  }

  // Helpers.

  private static JsonNode seller(Browser who) {
    Answer answer = who.get(SELLER);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static Answer upload(Browser who, JsonNode page) {
    return who.replace(
        TaxSettingsPage.SIGNATURE + "?version=" + page.required("signature").required("version").asLong(),
        "image/jpeg",
        Photo.jpeg(320, 120));
  }

  /** The refusal names exactly this field, and what is wrong with it. */
  private static void assertRefusedAt(String field, String code, Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(fieldsIn(answer)).isEqualTo(Map.of(field, code));
  }

  private static Map<String, String> fieldsIn(Answer answer) {
    var named = new HashMap<String, String>();
    JSON.readTree(answer.body())
        .required("errors")
        .forEach(error -> named.put(error.required("field").asString(), error.required("code").asString()));
    return named;
  }

  private void assertBroken(String change, String constraint) {
    assertThatThrownBy(() -> database.update("UPDATE invoice.store_contact SET " + change))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining(constraint);
  }

  private String rightsOn(String table) {
    return database.queryForObject(
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege(?, right_name)
        """,
        String.class,
        table);
  }

  /** What one admin did to the contact, oldest first. The entries come shortly after the save. */
  private List<String> historyOf(Person who, int expected) {
    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    new ArrayList<>(
                        database.queryForList(
                            """
                            SELECT action || ' ' || (
                                     SELECT string_agg(
                                              format('%s %s->%s', change ->> 'field',
                                                     coalesce(change ->> 'before', 'null'),
                                                     coalesce(change ->> 'after', 'null')),
                                              ', ' ORDER BY change ->> 'field')
                                       FROM jsonb_array_elements(changes) change)
                              FROM audit.audit_log
                             WHERE action = 'SELLER_CONTACT_CHANGED' AND subject IS NULL
                               AND actor = 'ADMIN' AND actor_id = ?
                             ORDER BY happened_at
                            """,
                            String.class,
                            who.id())),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }
}
