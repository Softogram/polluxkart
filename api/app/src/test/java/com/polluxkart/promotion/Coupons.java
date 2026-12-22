package com.polluxkart.promotion;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the tests of coupons do as the admin screens do it. The tests share one database, so every code is new. */
public final class Coupons {

  public static final String COUPONS = "/api/v1/admin/promotions/coupons";
  public static final JsonMapper JSON = new JsonMapper();

  private Coupons() {}

  /** A code that no other test has: 12 capitals and digits. */
  public static String newCode() {
    return ("T" + UUID.randomUUID().toString().replace("-", "")).substring(0, 12).toUpperCase(Locale.ROOT);
  }

  /** Today in India, where the days of a coupon are. */
  public static LocalDate today() {
    return LocalDate.now(ZoneId.of("Asia/Kolkata"));
  }

  /** A form of a percent coupon that runs from today, without an end, a minimum or a total limit. */
  public static Map<String, Object> percent(int percent) {
    var terms = new HashMap<String, Object>();
    terms.put("kind", "PERCENT");
    terms.put("percent", percent);
    terms.put("startsOn", today().toString());
    terms.put("perShopperLimit", 1);
    return terms;
  }

  /** A form of a fixed coupon that runs from today, without an end, a minimum or a total limit. */
  public static Map<String, Object> fixed(long amountPaise) {
    var terms = new HashMap<String, Object>();
    terms.put("kind", "FIXED");
    terms.put("amountPaise", amountPaise);
    terms.put("startsOn", today().toString());
    terms.put("perShopperLimit", 1);
    return terms;
  }

  /** The same form with one more field, or one field set to null. */
  public static Map<String, Object> with(Map<String, Object> terms, String field, @Nullable Object value) {
    var changed = new HashMap<>(terms);
    changed.put(field, value);
    return changed;
  }

  /** The form of a new coupon: its code beside its terms. */
  public static Map<String, Object> form(String code, Map<String, Object> terms) {
    return with(terms, "code", code);
  }

  /** Adds the coupon and returns its id. */
  public static String add(Browser admin, String code, Map<String, Object> terms) {
    Answer answer = admin.post(COUPONS, form(code, terms));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  public static JsonNode read(Browser admin, String id) {
    Answer answer = admin.get(COUPONS + "/" + id);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Changes the coupon from the version that it has now. */
  public static Answer change(Browser admin, String id, Map<String, Object> terms) {
    long version = read(admin, id).required("version").asLong();
    return admin.put(COUPONS + "/" + id + "?version=" + version, terms);
  }

  public static Answer status(Browser admin, String id, String status) {
    return admin.put(COUPONS + "/" + id + "/status", Map.of("status", status));
  }
}
