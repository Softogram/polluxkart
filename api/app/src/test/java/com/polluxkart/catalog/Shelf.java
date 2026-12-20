package com.polluxkart.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Fills the shop the way an admin does, through the API. */
final class Shelf {

  static final String PRODUCTS = "/api/v1/admin/catalog/products";
  static final String CATEGORIES = "/api/v1/admin/catalog/categories";
  static final String BRANDS = "/api/v1/admin/catalog/brands";

  private static final JsonMapper JSON = new JsonMapper();

  private final Browser admin;

  Shelf(Browser admin) {
    this.admin = admin;
  }

  static void empty(JdbcTemplate database) {
    database.update("DELETE FROM catalog.products");
    database.update("DELETE FROM catalog.brands");
    database.update("DELETE FROM catalog.categories WHERE parent_id IS NOT NULL");
    database.update("DELETE FROM catalog.categories");
  }

  String category(String name) {
    return add(CATEGORIES, Map.of("name", name));
  }

  String categoryInside(String parent, String name) {
    return add(CATEGORIES, Map.of("name", name, "parent", parent));
  }

  String brand(String name) {
    return add(BRANDS, Map.of("name", name));
  }

  /** @param more such as {@code "unit", "GB"} */
  String field(String category, String kind, String label, Map<String, Object> more) {
    var field = new HashMap<String, Object>();
    field.putAll(Map.of("kind", kind, "label", label, "group", "General", "choices", List.of()));
    field.putAll(Map.of("filterable", false, "comparable", false, "variant", false));
    field.putAll(more);
    return add(CATEGORIES + "/" + category + "/fields", field);
  }

  /** With all that the law asks for. */
  static Map<String, Object> form(String name, String category, String brand) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", name, "category", category, "brand", brand));
    form.putAll(Map.of("hsnCode", "8517", "gstRateBps", 1800, "countryOfOrigin", "IN"));
    form.put("maker", "Acme Electronics, 1 Example Road, Pune 411001");
    return form;
  }

  static Map<String, Object> sku(String code, long pricePaise, Map<String, String> options) {
    var sku = new HashMap<String, Object>();
    sku.putAll(Map.of("code", code, "mrpPaise", 34_999_00, "pricePaise", pricePaise));
    sku.putAll(Map.of("active", true, "options", options));
    return sku;
  }

  String product(Map<String, Object> form) {
    return add(PRODUCTS, form);
  }

  /** On sale, with one version. */
  String publishedProduct(String name, String category, String brand) {
    String id = product(form(name, category, brand));
    String code = name.toUpperCase(Locale.ROOT).replace(' ', '-');
    done(admin.post(change(id, "/skus"), sku(code, 29_999_00, Map.of())));
    done(admin.post(change(id, "/publish"), Map.of()));
    return id;
  }

  JsonNode read(String product) {
    Answer answer = admin.get(PRODUCTS + "/" + product);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The id of the version that was added as the first, second or third one, counted from 0. */
  String skuOf(String product, int place) {
    return read(product).required("skus").required(place).required("id").asString();
  }

  /** The address of a change by somebody who has just read the product. */
  String change(String product, String what) {
    return PRODUCTS + "/" + product + what + "?version=" + read(product).required("version");
  }

  static void done(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
  }

  private String add(String address, Map<String, Object> form) {
    Answer answer = admin.post(address, form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }
}
