package com.polluxkart.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Photo;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Fills the shop the way an admin does, through the API. Other services' tests use it too, such as the cart's. */
public final class Shelf {

  public static final String PRODUCTS = "/api/v1/admin/catalog/products";
  public static final String CATEGORIES = "/api/v1/admin/catalog/categories";
  public static final String BRANDS = "/api/v1/admin/catalog/brands";
  public static final String PICTURES = "/api/v1/admin/media/pictures";

  private static final JsonMapper JSON = new JsonMapper();

  private final Browser admin;

  public Shelf(Browser admin) {
    this.admin = admin;
  }

  public static void empty(JdbcTemplate database) {
    database.update("DELETE FROM catalog.products");
    database.update("DELETE FROM catalog.brands");
    database.update("DELETE FROM catalog.categories WHERE parent_id IS NOT NULL");
    database.update("DELETE FROM catalog.categories");
  }

  public String category(String name) {
    return add(CATEGORIES, Map.of("name", name));
  }

  public String categoryInside(String parent, String name) {
    return add(CATEGORIES, Map.of("name", name, "parent", parent));
  }

  public String brand(String name) {
    return add(BRANDS, Map.of("name", name));
  }

  /** @param more such as {@code "unit", "GB"} */
  public String field(String category, String kind, String label, Map<String, Object> more) {
    var field = new HashMap<String, Object>();
    field.putAll(Map.of("kind", kind, "label", label, "group", "General", "choices", List.of()));
    field.putAll(Map.of("filterable", false, "comparable", false, "variant", false));
    field.putAll(more);
    return add(CATEGORIES + "/" + category + "/fields", field);
  }

  /** With all that the law asks for. */
  public static Map<String, Object> form(String name, String category, String brand) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", name, "category", category, "brand", brand));
    form.putAll(Map.of("hsnCode", "8517", "gstRateBps", 1800, "countryOfOrigin", "IN"));
    form.put("maker", "Acme Electronics, 1 Example Road, Pune 411001");
    return form;
  }

  public static Map<String, Object> sku(String code, long pricePaise, Map<String, String> options) {
    var sku = new HashMap<String, Object>();
    sku.putAll(Map.of("code", code, "mrpPaise", 34_999_00, "pricePaise", pricePaise));
    sku.putAll(Map.of("active", true, "options", options));
    return sku;
  }

  public String product(Map<String, Object> form) {
    return add(PRODUCTS, form);
  }

  /** Uploads one that nobody has seen before, and returns its id. */
  public String picture() {
    byte[] photo = Photo.jpeg(640, 480);
    return idIn(admin.upload(PICTURES, "image/jpeg", BodyPublishers.ofByteArray(photo)));
  }

  /** One line of the list of pictures that a product gets. */
  public static Map<String, Object> shown(String picture, String alt) {
    return new HashMap<>(Map.of("picture", picture, "alt", alt));
  }

  /** All pictures of a product, in place of those that it had. */
  @SafeVarargs
  public final Answer illustrate(String product, Map<String, Object>... pictures) {
    return admin.put(change(product, "/pictures"), Map.of("items", List.of(pictures)));
  }

  /** On sale, with one version and one picture. */
  public String publishedProduct(String name, String category, String brand) {
    String id = product(form(name, category, brand));
    String code = name.toUpperCase(Locale.ROOT).replace(' ', '-');
    done(admin.post(change(id, "/skus"), sku(code, 29_999_00, Map.of())));
    done(illustrate(id, shown(picture(), name + " from the front")));
    done(admin.post(change(id, "/publish"), Map.of()));
    return id;
  }

  /** A product with one version. Straight into the database, because an admin needs a minute for so many. */
  public static void copy(JdbcTemplate database, String name, int times) {
    database.update(
        """
        WITH original AS (SELECT * FROM catalog.products WHERE name = ?
        ), copy AS (
          INSERT INTO catalog.products
                 (slug, category_id, brand_id, name, hsn_code, gst_rate_bps, country_of_origin, maker,
                  pieces, status, created_at, published_at)
          SELECT slug || '-' || number, category_id, brand_id, name || ' ' || number, hsn_code,
                 gst_rate_bps, country_of_origin, maker, pieces, status, created_at, published_at
            FROM original, generate_series(1, ?) AS number
          RETURNING id
        ), picture AS (
          INSERT INTO catalog.product_pictures (product_id, position, picture_id, alt)
          SELECT copy.id, position, picture_id, alt
            FROM copy, original JOIN catalog.product_pictures ON product_id = original.id
        ), spec AS (
          INSERT INTO catalog.product_specs (product_id, field_id, text, number, yes_no)
          SELECT copy.id, field_id, text, number, yes_no
            FROM copy, original JOIN catalog.product_specs ON product_id = original.id
        ), version AS (
          INSERT INTO catalog.skus (product_id, code, mrp_paise, price_paise, is_active, position)
          SELECT copy.id, upper(cast(copy.id AS text)), mrp_paise, price_paise,
                 is_active, position
            FROM copy, original JOIN catalog.skus ON product_id = original.id
          RETURNING id
        )
        INSERT INTO catalog.sku_options (sku_id, field_id, value)
        SELECT version.id, field_id, value
          FROM version, original
          JOIN catalog.skus sku ON sku.product_id = original.id
          JOIN catalog.sku_options ON sku_id = sku.id
        """,
        name,
        times);
  }

  public JsonNode read(String product) {
    Answer answer = admin.get(PRODUCTS + "/" + product);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The id of the version that was added as the first, second or third one, counted from 0. */
  public String skuOf(String product, int place) {
    return read(product).required("skus").required(place).required("id").asString();
  }

  /** The address of a change by somebody who has just read the product. */
  public String change(String product, String what) {
    return PRODUCTS + "/" + product + what + "?version=" + read(product).required("version");
  }

  public static void done(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
  }

  private String add(String address, Map<String, Object> form) {
    return idIn(admin.post(address, form));
  }

  private static String idIn(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }
}
