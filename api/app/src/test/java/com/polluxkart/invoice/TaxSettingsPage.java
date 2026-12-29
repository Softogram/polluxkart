package com.polluxkart.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Photo;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What an admin does on the page of the tax settings. Every value is made up: no PAN has the digits 0000, and the phone
 * number and the email address are nobody's. The settings are one row that the whole shop shares, so a test that changes
 * them ends with {@link #asANewShopHasThem}.
 */
public final class TaxSettingsPage {

  public static final String SETTINGS = "/api/v1/admin/invoices/settings";
  public static final String SIGNATURE = SETTINGS + "/signature";
  public static final String CONTACT = SETTINGS + "/contact";

  /** Of a shop in Uttar Pradesh, and of one in Karnataka. */
  public static final String GSTIN_OF_UP = "09AAAAA0000A1Z0";

  public static final String GSTIN_OF_KARNATAKA = "29AAAAA0000A1ZY";

  private static final JsonMapper JSON = new JsonMapper();

  private TaxSettingsPage() {}

  /** Only the state is known, and there is no signature and no contact. The versions go on counting. */
  public static void asANewShopHasThem(JdbcTemplate database) {
    database.update(
        """
        UPDATE invoice.store_settings
           SET state = 'UTTAR_PRADESH', legal_name = NULL, gstin = NULL, address_line1 = NULL, address_line2 = NULL,
               city = NULL, pincode = NULL, invoice_prefix = NULL
        """);
    database.update("UPDATE invoice.store_signature SET picture = NULL, sha256 = NULL");
    database.update(
        """
        UPDATE invoice.store_contact
           SET support_email = NULL, support_phone = NULL, grievance_officer_name = NULL,
               grievance_officer_designation = NULL
        """);
  }

  /** How shoppers reach a made-up shop. */
  public static Map<String, Object> contact() {
    var form = new HashMap<String, Object>();
    form.put("supportEmail", "care@example.com");
    form.put("supportPhone", "9876543210");
    form.put("grievanceOfficerName", "Asha Example");
    form.put("grievanceOfficerDesignation", "Proprietor");
    return form;
  }

  /** The same contact with one other value, which may be null. */
  public static Map<String, Object> contactWith(String field, Object value) {
    Map<String, Object> form = contact();
    form.put(field, value);
    return form;
  }

  /** From the newest version of the contact, as a page does that was just loaded. */
  public static Answer saveContact(Browser admin, Map<String, Object> form) {
    return saveContact(admin, read(admin).required("contact").required("version").asLong(), form);
  }

  public static Answer saveContact(Browser admin, long version, Map<String, Object> form) {
    return admin.put(CONTACT + "?version=" + version, form);
  }

  /** What every page shows about the seller: the details and the contact. It needs no signature. */
  public static void shownOnPages(Browser admin) {
    Answer details = save(admin, form());
    assertThat(details.status()).as(details.body()).isEqualTo(204);
    Answer contact = saveContact(admin, contact());
    assertThat(contact.status()).as(contact.body()).isEqualTo(204);
  }

  /** Every field, for a shop in Lucknow. */
  public static Map<String, Object> form() {
    var form = new HashMap<String, Object>();
    form.put("state", "UTTAR_PRADESH");
    form.put("legalName", "Example Traders");
    form.put("gstin", GSTIN_OF_UP);
    form.put("addressLine1", "1 Example Road");
    form.put("addressLine2", "Example Market");
    form.put("city", "Lucknow");
    form.put("pincode", "226001");
    form.put("invoicePrefix", "PK");
    return form;
  }

  /** The same form with one other value, which may be null. */
  public static Map<String, Object> formWith(String field, Object value) {
    Map<String, Object> form = form();
    form.put(field, value);
    return form;
  }

  public static JsonNode read(Browser admin) {
    Answer answer = admin.get(SETTINGS);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** From the newest version, as a page does that was just loaded. */
  public static Answer save(Browser admin, Map<String, Object> form) {
    return save(admin, read(admin).required("version").asLong(), form);
  }

  public static Answer save(Browser admin, long version, Map<String, Object> form) {
    return admin.put(SETTINGS + "?version=" + version, form);
  }

  /** Everything that an invoice needs: the form, and a picture of a signature. */
  public static void complete(Browser admin) {
    Answer details = save(admin, form());
    assertThat(details.status()).as(details.body()).isEqualTo(204);
    long version = read(admin).required("signature").required("version").asLong();
    Answer picture = admin.replace(SIGNATURE + "?version=" + version, "image/jpeg", Photo.jpeg(400, 200));
    assertThat(picture.status()).as(picture.body()).isEqualTo(204);
  }

  /** The shop moves to Bengaluru. */
  public static void moveToKarnataka(Browser admin) {
    Map<String, Object> form = form();
    form.putAll(Map.of("state", "KARNATAKA", "gstin", GSTIN_OF_KARNATAKA, "city", "Bengaluru", "pincode", "560001"));
    Answer answer = save(admin, form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
  }
}
