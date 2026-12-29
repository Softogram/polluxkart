package com.polluxkart.invoice;

import static com.polluxkart.invoice.TaxSettingsPage.GSTIN_OF_KARNATAKA;
import static com.polluxkart.invoice.TaxSettingsPage.GSTIN_OF_UP;
import static com.polluxkart.invoice.TaxSettingsPage.SETTINGS;
import static com.polluxkart.invoice.TaxSettingsPage.SIGNATURE;
import static com.polluxkart.invoice.TaxSettingsPage.form;
import static com.polluxkart.invoice.TaxSettingsPage.formWith;
import static com.polluxkart.invoice.TaxSettingsPage.read;
import static com.polluxkart.invoice.TaxSettingsPage.save;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Photo;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.StoreTaxDetails;
import com.polluxkart.shared.IndianState;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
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
 * The tax settings of the shop (#154): an admin's browser saves them through every filter, and each row and entry of
 * the history is read back from its table. The ids are those of the test plan,
 * docs/design/test/issue-154-store-tax-settings.md.
 */
@IntegrationTest
class TaxSettingsAdminTest {

  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private InvoiceApi invoice;

  private Person admin;
  private Browser browser;

  @BeforeEach
  void anAdminOfANewShop() {
    asANewShopHasThem();
    admin = people.admin(port);
    browser = admin.browser();
  }

  @AfterEach
  void asANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  /** I1. */
  @Test
  void aNewShopKnowsOnlyItsState() {
    JsonNode settings = read(browser);

    assertThat(settings.required("state").asString()).isEqualTo("UTTAR_PRADESH");
    for (String field : form().keySet()) {
      assertThat(settings.required(field).isNull()).as(field).isEqualTo(!field.equals("state"));
    }
    assertThat(settings.required("complete").asBoolean()).isFalse();
    assertThat(settings.required("signature").required("sha256").isNull()).isTrue();
    Answer picture = browser.get(SIGNATURE);
    assertThat(picture.status()).isEqualTo(404);
    assertThat(picture.code()).isEqualTo("signature_not_found");
    assertThat(invoice.taxDetails()).isEqualTo(new StoreTaxDetails(IndianState.UTTAR_PRADESH, null, false));
  }

  /** I2: every field, read back from the table, from the page and by another service. */
  @Test
  void anAdminSavesEveryField() {
    long version = read(browser).required("version").asLong();

    Answer answer = save(browser, version, form());

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    Map<String, Object> row = database.queryForMap("SELECT * FROM invoice.store_settings");
    assertThat(row)
        .containsEntry("state", "UTTAR_PRADESH")
        .containsEntry("legal_name", "Example Traders")
        .containsEntry("gstin", GSTIN_OF_UP)
        .containsEntry("address_line1", "1 Example Road")
        .containsEntry("address_line2", "Example Market")
        .containsEntry("city", "Lucknow")
        .containsEntry("pincode", "226001")
        .containsEntry("invoice_prefix", "PK")
        .containsEntry("version", version + 1);
    JsonNode page = read(browser);
    form().forEach((field, value) -> assertThat(page.required(field).asString()).as(field).isEqualTo(value));
    assertThat(page.required("version").asLong()).isEqualTo(version + 1);
    assertThat(invoice.taxDetails())
        .isEqualTo(
            new StoreTaxDetails(
                IndianState.UTTAR_PRADESH,
                new StoreTaxDetails.Seller(
                    "Example Traders", GSTIN_OF_UP, "1 Example Road", "Example Market", "Lucknow", "226001"),
                false));
    assertThat(historyOf(admin, 1))
        .containsExactly(
            "TAX_SETTINGS_CHANGED GSTIN null->" + GSTIN_OF_UP
                + ", INVOICE_PREFIX null->PK, LEGAL_NAME null->Example Traders"
                + ", REGISTERED_ADDRESS null->1 Example Road, Example Market, Lucknow 226001");
  }

  /** I3: one entry for one save, with only what was different, from what to what. */
  @Test
  void theHistoryHoldsOnlyWhatChanged() {
    assertThat(save(browser, form()).status()).isEqualTo(204);

    assertThat(save(browser, formWith("legalName", "Example Traders and Sons")).status()).isEqualTo(204);
    TaxSettingsPage.moveToKarnataka(browser);

    assertThat(historyOf(admin, 3).subList(1, 3))
        .containsExactly(
            "TAX_SETTINGS_CHANGED LEGAL_NAME Example Traders->Example Traders and Sons",
            "TAX_SETTINGS_CHANGED GSTIN " + GSTIN_OF_UP + "->" + GSTIN_OF_KARNATAKA
                + ", LEGAL_NAME Example Traders and Sons->Example Traders"
                + ", REGISTERED_ADDRESS 1 Example Road, Example Market, Lucknow 226001"
                + "->1 Example Road, Example Market, Bengaluru 560001"
                + ", SHOP_STATE UTTAR_PRADESH->KARNATAKA");
  }

  /** I4: spaces and small letters are what people type, and not what an invoice prints. */
  @Test
  void whatWasTypedIsPutRight() {
    Map<String, Object> typed = form();
    typed.put("legalName", "  Example   Traders ");
    typed.put("gstin", " 09aaaaa 0000a 1z0 ");
    typed.put("addressLine2", "   ");
    typed.put("pincode", "226 001");
    typed.put("invoicePrefix", " pk ");

    Answer answer = save(browser, typed);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode page = read(browser);
    assertThat(page.required("legalName").asString()).isEqualTo("Example Traders");
    assertThat(page.required("gstin").asString()).isEqualTo(GSTIN_OF_UP);
    assertThat(page.required("addressLine2").isNull()).isTrue();
    assertThat(page.required("pincode").asString()).isEqualTo("226001");
    assertThat(page.required("invoicePrefix").asString()).isEqualTo("PK");
  }

  /** I5: a save that changes nothing leaves no trace, also when it is typed in another way. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    assertThat(save(browser, form()).status()).isEqualTo(204);
    JsonNode before = read(browser);

    assertThat(save(browser, form()).status()).isEqualTo(204);
    assertThat(save(browser, formWith("gstin", GSTIN_OF_UP.toLowerCase())).status()).isEqualTo(204);
    assertThat(read(browser)).isEqualTo(before);
    assertThat(save(browser, formWith("addressLine2", null)).status()).isEqualTo(204);

    assertThat(historyOf(admin, 2).get(1))
        .isEqualTo(
            "TAX_SETTINGS_CHANGED REGISTERED_ADDRESS 1 Example Road, Example Market, Lucknow 226001"
                + "->1 Example Road, Lucknow 226001");
  }

  /** I6: the second admin saw the same page, and must not undo what the first one saved. */
  @Test
  void twoAdminsWhoSawTheSamePageSaveOnce() throws Exception {
    long version = read(browser).required("version").asLong();
    Person other = people.admin(port);

    List<Answer> answers =
        Browser.atOnce(
            () -> save(browser, version, formWith("legalName", "The First")),
            () -> save(other.browser(), version, formWith("legalName", "The Second")));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    boolean first = answers.get(0).status() == 204;
    assertThat(answers.get(first ? 1 : 0).code()).isEqualTo("concurrent_update");
    JsonNode page = read(browser);
    assertThat(page.required("legalName").asString()).isEqualTo(first ? "The First" : "The Second");
    assertThat(page.required("version").asLong()).isEqualTo(version + 1);
    assertThat(historyOf(first ? admin : other, 1)).hasSize(1);
    assertThat(historyOf(first ? other : admin, 0)).as("the refused save left nothing in the history").isEmpty();
  }

  /** I7. */
  @Test
  void aSaveWithAnOldVersionChangesNothing() {
    long version = read(browser).required("version").asLong();
    assertThat(save(browser, version, form()).status()).isEqualTo(204);
    JsonNode before = read(browser);

    Answer late = save(browser, version, formWith("legalName", "Too Late"));

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    assertThat(read(browser)).isEqualTo(before);
    assertThat(browser.put(SETTINGS, form()).status()).as("without a version").isEqualTo(400);
  }

  /** I8: nothing may be left out, and the refusal names the field. */
  @ParameterizedTest
  @ValueSource(strings = {"state", "legalName", "gstin", "addressLine1", "city", "pincode", "invoicePrefix"})
  void whatIsMissingIsNamed(String field) {
    JsonNode before = read(browser);

    assertRefusedAt(field, "required", save(browser, formWith(field, null)));
    if (!field.equals("state")) {
      assertRefusedAt(field, "required", save(browser, formWith(field, "   ")));
    }
    assertThat(read(browser)).isEqualTo(before);
  }

  /** I9: each field alone. */
  @ParameterizedTest(name = "{0}: {1}")
  @CsvSource(
      delimiter = '|',
      value = {
        "gstin         | 09AAAAA0000A1Z     | invalid_format",
        "gstin         | 09AAAAA0000A1Z00   | invalid_format",
        "gstin         | 09AAAAA0000A0Z0    | invalid_format",
        "gstin         | 09AAAAA0000A1Y0    | invalid_format",
        "pincode       | 026001             | invalid_format",
        "pincode       | 2260011            | invalid_format",
        "invoicePrefix | PKRT               | invalid_format",
        "invoicePrefix | P/K                | invalid_format",
        "invoicePrefix | P-K                | invalid_format",
      })
  void aFieldOfAnotherFormIsNamed(String field, String value, String code) {
    JsonNode before = read(browser);

    assertRefusedAt(field, code, save(browser, formWith(field, value)));

    assertThat(read(browser)).isEqualTo(before);
  }

  /** I10: as long as an invoice has room for, and not one character more. */
  @ParameterizedTest
  @CsvSource({"legalName, 100", "addressLine1, 100", "addressLine2, 100", "city, 50"})
  void aTextHasAnEnd(String field, int most) {
    assertThat(save(browser, formWith(field, "x".repeat(most))).status()).isEqualTo(204);

    assertRefusedAt(field, "invalid_length", save(browser, formWith(field, "x".repeat(most + 1))));
    assertThat(read(browser).required(field).asString()).hasSize(most);
  }

  /** D11 of #157 and of #434: the numbers of credit notes begin with CN and of challans with DC, however typed. */
  @ParameterizedTest
  @ValueSource(strings = {"CN", " cn ", "DC", " dc "})
  void thePrefixesOfTheOtherPapersAreRefused(String prefix) {
    JsonNode before = read(browser);

    Answer answer = save(browser, formWith("invoicePrefix", prefix));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("invoice_prefix_reserved");
    assertThat(read(browser)).isEqualTo(before);
  }

  /** I11: what the fields say together. The code begins with the field that the page marks. */
  @ParameterizedTest(name = "{0} with {1}: {2}")
  @CsvSource({
    "UTTAR_PRADESH, 09AAAAA0000A1Z1, gstin_mistyped",
    "UTTAR_PRADESH, 09AAAAB0000A1Z0, gstin_mistyped",
    "UTTAR_PRADESH, 29AAAAA0000A1ZY, gstin_of_another_state",
    "KARNATAKA, 09AAAAA0000A1Z0, gstin_of_another_state",
    "CHANDIGARH, 09AAAAA0000A1Z0, state_charges_utgst",
    "LADAKH, 09AAAAA0000A1Z0, state_charges_utgst"
  })
  void aNumberThatDoesNotFitIsRefused(String state, String gstin, String code) {
    JsonNode before = read(browser);
    Map<String, Object> form = form();
    form.putAll(Map.of("state", state, "gstin", gstin));

    Answer answer = save(browser, form);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    assertThat(answer.body()).as("the refusal does not repeat the number").doesNotContain(gstin);
    assertThat(read(browser)).isEqualTo(before);
  }

  /** I12: a state that is none. */
  @Test
  void aStateThatDoesNotExistIsRefused() {
    assertThat(save(browser, formWith("state", "ATLANTIS")).status()).isEqualTo(400);
    assertThat(read(browser).required("state").asString()).isEqualTo("UTTAR_PRADESH");
  }

  /** I13: the picture is kept in the invoice schema, and only the page of an admin gets it back. */
  @Test
  void anAdminUploadsTheSignature() throws Exception {
    assertThat(save(browser, form()).status()).isEqualTo(204);
    JsonNode before = read(browser);

    Answer answer = upload(browser, before, Photo.jpeg(500, 200));

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    byte[] kept = database.queryForObject("SELECT picture FROM invoice.store_signature", byte[].class);
    assertThat(browser.download(SIGNATURE)).isEqualTo(kept).startsWith(0xFF, 0xD8, 0xFF);
    assertThat(browser.headerOfLastAnswer("Content-Type")).containsExactly("image/jpeg");
    assertThat(browser.headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(kept));
    JsonNode page = read(browser);
    assertThat(page.required("signature").required("sha256").asString()).isEqualTo(hash);
    assertThat(page.required("signature").required("version").asLong()).isEqualTo(signatureVersion(before) + 1);
    assertThat(page.required("version")).as("the fields kept their version").isEqualTo(before.required("version"));
    assertThat(page.required("complete").asBoolean()).isTrue();
    assertThat(invoice.taxDetails().complete()).isTrue();
    assertThat(historyOf(admin, 2).get(1)).isEqualTo("TAX_SIGNATURE_CHANGED SIGNATURE_SHA256 null->" + hash);
  }

  /** I14: the history names the old and the new picture, and a second upload of the same one leaves no trace. */
  @Test
  void aNewSignatureTakesThePlaceOfTheOld() {
    byte[] second = Photo.jpeg(300, 120);
    assertThat(upload(browser, read(browser), Photo.jpeg(300, 120)).status()).isEqualTo(204);
    String first = hashOnThePage();

    assertThat(upload(browser, read(browser), second).status()).isEqualTo(204);
    JsonNode after = read(browser);
    assertThat(upload(browser, after, second).status()).isEqualTo(204);

    assertThat(read(browser)).isEqualTo(after);
    assertThat(hashOnThePage()).isNotEqualTo(first);
    assertThat(historyOf(admin, 2).get(1))
        .isEqualTo("TAX_SIGNATURE_CHANGED SIGNATURE_SHA256 " + first + "->" + hashOnThePage());
    assertThat(after.required("complete").asBoolean()).as("the details are missing").isFalse();
  }

  /** I15. */
  @Test
  void twoAdminsWhoSawTheSameSignatureReplaceItOnce() throws Exception {
    JsonNode page = read(browser);
    Person other = people.admin(port);

    List<Answer> answers =
        Browser.atOnce(
            () -> upload(browser, page, Photo.jpeg(300, 120)),
            () -> upload(other.browser(), page, Photo.jpeg(300, 120)));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    assertThat(answers).extracting(Answer::code).contains("concurrent_update");
    assertThat(signatureVersion(read(browser))).isEqualTo(signatureVersion(page) + 1);
  }

  /** I16: only a whole JPEG of a signature's size, whatever the request says that it is. */
  @Test
  void whatIsNoSignatureIsRefused() {
    JsonNode before = read(browser);
    String address = SIGNATURE + "?version=" + signatureVersion(before);
    byte[] png = Photo.file("png", 300, 120, 1);

    assertRefused(400, "signature_unreadable", browser.replace(address, "image/jpeg", png));
    assertRefused(400, "signature_unreadable", browser.replace(address, "image/jpeg", new byte[] {1, 2, 3}));
    assertRefused(400, "signature_wrong_size", browser.replace(address, "image/jpeg", Photo.jpeg(601, 100)));
    assertRefused(400, "signature_wrong_size", browser.replace(address, "image/jpeg", Photo.jpeg(199, 100)));
    assertRefused(415, "unsupported_media_type", browser.replace(address, "image/png", png));
    assertRefused(413, "payload_too_large", browser.replace(address, "image/jpeg", new byte[128 * 1024 + 1]));

    assertThat(read(browser)).isEqualTo(before);
    assertThat(historyOf(admin, 0)).isEmpty();
  }

  /** I17: nobody else, on each of the four addresses, also not an admin who has not entered the code yet. */
  @Test
  void onlyAnAdminWithACodeReadsOrChangesAnything() {
    assertThat(save(browser, form()).status()).isEqualTo(204);
    assertThat(upload(browser, read(browser), Photo.jpeg(300, 120)).status()).isEqualTo(204);
    JsonNode before = read(browser);
    byte[] picture = Photo.jpeg(300, 120);
    var visitors =
        Map.of(
            "unauthenticated", new Browser(port),
            "forbidden", people.shopper(port).browser(),
            "totp_required", people.adminWithoutCode(port).browser());

    visitors.forEach(
        (code, visitor) -> {
          int status = code.equals("unauthenticated") ? 401 : 403;
          assertRefused(status, code, visitor.get(SETTINGS));
          assertRefused(status, code, visitor.get(SIGNATURE));
          assertRefused(status, code, save(visitor, before.required("version").asLong(), formWith("city", "Agra")));
          assertRefused(status, code, upload(visitor, before, picture));
        });

    assertThat(read(browser)).isEqualTo(before);
  }

  /** I18: one row of each, which the shop never adds to or takes away, and what the rules above say once more. */
  @Test
  void theDatabaseKeepsTheRulesToo() {
    for (String table : List.of("invoice.store_settings", "invoice.store_signature")) {
      assertThat(rightsOn(table)).as(table).isEqualTo("SELECT UPDATE");
      assertThat(database.queryForObject("SELECT count(*) FROM " + table, Long.class)).isEqualTo(1);
    }
    assertThat(save(browser, form()).status()).isEqualTo(204);

    assertBroken("store_settings SET id = false", "store_settings_one_row");
    assertBroken("store_settings SET state = 'LADAKH'", "store_settings_state_without_utgst");
    assertBroken("store_settings SET gstin = '09aaaaa0000a1z0'", "store_settings_gstin_form");
    assertBroken("store_settings SET gstin = NULL", "store_settings_all_or_none");
    assertBroken("store_settings SET legal_name = ''", "store_settings_legal_name_length");
    assertBroken("store_settings SET address_line1 = repeat('x', 101)", "store_settings_address_line1_length");
    assertBroken("store_settings SET address_line2 = ''", "store_settings_address_line2_length");
    assertBroken("store_settings SET city = repeat('x', 51)", "store_settings_city_length");
    assertBroken("store_settings SET pincode = '026001'", "store_settings_pincode_form");
    assertBroken("store_settings SET invoice_prefix = 'PKRT'", "store_settings_invoice_prefix_form");
    assertBroken(
        "store_settings SET legal_name = NULL, gstin = NULL, address_line1 = NULL, city = NULL, pincode = NULL,"
            + " invoice_prefix = NULL",
        "store_settings_address_line2_not_alone");
    assertBroken("store_signature SET id = false", "store_signature_one_row");
    assertBroken("store_signature SET sha256 = repeat('a', 64)", "store_signature_both_or_none");
    assertBroken("store_signature SET picture = 'x', sha256 = 'abc'", "store_signature_sha256_form");
    assertBroken(
        "store_signature SET picture = convert_to(repeat('x', 524289), 'UTF8'), sha256 = repeat('a', 64)",
        "store_signature_picture_size");
  }

  // Helpers.

  private Answer upload(Browser who, JsonNode page, byte[] jpeg) {
    return who.replace(SIGNATURE + "?version=" + signatureVersion(page), "image/jpeg", jpeg);
  }

  private static long signatureVersion(JsonNode page) {
    return page.required("signature").required("version").asLong();
  }

  private String hashOnThePage() {
    return read(browser).required("signature").required("sha256").asString();
  }

  private static void assertRefused(int status, String code, Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    assertThat(answer.code()).isEqualTo(code);
  }

  /** The refusal names exactly this field, and what is wrong with it. */
  private static void assertRefusedAt(String field, String code, Answer answer) {
    assertRefused(400, "validation_failed", answer);
    var named = new HashMap<String, String>();
    JSON.readTree(answer.body())
        .required("errors")
        .forEach(error -> named.put(error.required("field").asString(), error.required("code").asString()));
    assertThat(named).isEqualTo(Map.of(field, code));
  }

  private void assertBroken(String update, String constraint) {
    assertThatThrownBy(() -> database.update("UPDATE invoice." + update))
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

  /** What one admin did to the tax settings, oldest first. The entries come shortly after the save. */
  private List<String> historyOf(Person who, int expected) {
    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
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
                         WHERE action IN ('TAX_SETTINGS_CHANGED', 'TAX_SIGNATURE_CHANGED') AND subject IS NULL
                           AND actor = 'ADMIN' AND actor_id = ?
                         ORDER BY happened_at
                        """,
                        String.class,
                        who.id()),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }
}
