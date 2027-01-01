package com.polluxkart.catalog;

import static com.polluxkart.Browser.atOnce;
import static com.polluxkart.catalog.Shelf.PRODUCTS;
import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** How an admin enters what the shop sells. */
@IntegrationTest
class ProductsTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  private Browser other;
  private Shelf shelf;
  private String phones;
  private String samsung;

  @BeforeEach
  void aShopForPhones() {
    Shelf.empty(database);
    admin = people.admin(port);
    browser = admin.browser();
    other = people.admin(port).browser();
    shelf = new Shelf(browser);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
  }

  @Test
  void aProductComesBackAsItWasEntered() {
    var form = form(" Galaxy  A56 ", phones, samsung);
    form.put("modelNumber", "SM-A566B");
    form.put("description", "A bright display.\n\n- 5G\n- Two SIM cards\n");
    form.put("warrantyMonths", 12);
    form.put("pieces", 2);

    JsonNode product = shelf.read(shelf.product(form));

    assertThat(product.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(product.required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertThat(product.required("status").asString()).isEqualTo("DRAFT");
    assertThat(product.required("modelNumber").asString()).isEqualTo("SM-A566B");
    assertThat(product.required("description").asString())
        .isEqualTo("A bright display.\n\n- 5G\n- Two SIM cards");
    assertThat(product.required("warrantyMonths").asInt()).isEqualTo(12);
    assertThat(product.required("pieces").asInt()).isEqualTo(2);
    assertThat(product.required("hsnCode").asString()).isEqualTo("8517");
    assertThat(product.required("gstRateBps").asInt()).isEqualTo(1800);
    assertThat(product.required("wasShown").asBoolean()).isFalse();
  }

  @Test
  void aBoxHoldsOneWhenNobodySaysAnythingElse() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));

    assertThat(shelf.read(id).required("pieces").asInt()).isEqualTo(1);
  }

  @Test
  void theWebAddressNamesTheBrandOnceAndNeverChanges() {
    String id = shelf.product(form("Samsung Galaxy A56", phones, samsung));

    done(browser.put(shelf.change(id, ""), form("Galaxy A56 5G", phones, samsung)));

    assertThat(shelf.read(id).required("name").asString()).isEqualTo("Galaxy A56 5G");
    assertThat(shelf.read(id).required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertExists(browser.post(PRODUCTS, form("GALAXY A56", phones, samsung)));
  }

  /** The web address stays when the name changes, so it cannot find two products with one name. */
  @Test
  void aBrandHasEachNameOnce() {
    String a56 = shelf.product(form("Galaxy A56", phones, samsung));
    String a36 = shelf.product(form("Galaxy A36", phones, samsung));
    String acme = shelf.brand("Acme");

    assertExists(browser.put(shelf.change(a36, ""), form("GALAXY A56", phones, samsung)));
    assertThat(shelf.read(a36).required("name").asString()).isEqualTo("Galaxy A36");

    done(browser.put(shelf.change(a56, ""), form("Galaxy A56 5G", phones, samsung)));
    assertExists(browser.post(PRODUCTS, form("galaxy a56 5g", phones, samsung)));
    String ofAcme = shelf.product(form("Galaxy A56 5G", phones, acme));
    assertExists(browser.put(shelf.change(ofAcme, ""), form("Galaxy A56 5G", phones, samsung)));
    done(browser.put(shelf.change(a36, ""), form("Galaxy A56", phones, samsung)));
  }

  @ParameterizedTest
  @CsvSource({
    "name,            ' ',   required",
    "category,        '',    required",
    "brand,           '',    required",
    "hsnCode,         85171, invalid_format",
    "gstRateBps,      4001,  out_of_range",
    "gstRateBps,      -1,    out_of_range",
    "warrantyMonths,  0,     out_of_range",
    "warrantyMonths,  241,   out_of_range",
    "pieces,          0,     out_of_range",
    "pieces,          1001,  out_of_range",
    "countryOfOrigin, India, invalid",
    "countryOfOrigin, XX,    invalid"
  })
  void aValueThatCannotBeIsRefusedAtItsField(String field, String value, String code) {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    var form = form("Galaxy A36", phones, samsung);
    form.put(field, value.isEmpty() ? null : asSent(field, value));

    for (Answer answer :
        List.of(browser.post(PRODUCTS, form), browser.put(shelf.change(id, ""), form))) {
      assertRefusedAt(field, code, answer);
    }
    assertThat(shelf.read(id).required("name").asString()).isEqualTo("Galaxy A56");
  }

  @ParameterizedTest
  @CsvSource({
    "name, 120", "modelNumber, 60", "description, 10000", "maker, 300"
  })
  void aTextHasALimitThatTheDatabaseKnowsToo(String field, int limit) {
    var form = form("Galaxy A56", phones, samsung);
    form.put(field, "a".repeat(limit));
    String id = shelf.product(form);
    form.put(field, "a".repeat(limit + 1));

    assertRefusedAt(field, "invalid_length", browser.put(shelf.change(id, ""), form));
    assertThat(shelf.read(id).required(field).asString()).hasSize(limit);
  }

  /** Our code asks for all of this first. A mistake in it must not reach what shoppers see. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          products_slug_uq                | products SET slug = 'same'
          products_slug_form              | products SET slug = 'A 56'
          products_name_uq                | products SET name = 'GALAXY A56' WHERE slug = 'samsung-galaxy-a36'
          products_name_length            | products SET name = ''
          products_name_length            | products SET name = repeat('a', 121)
          products_model_number_length    | products SET model_number = ''
          products_model_number_length    | products SET model_number = repeat('a', 61)
          products_description_length     | products SET description = ''
          products_description_length     | products SET description = repeat('a', 10001)
          products_country_form           | products SET country_of_origin = 'India'
          products_country_form           | products SET country_of_origin = 'in'
          products_maker_length           | products SET maker = ''
          products_maker_length           | products SET maker = repeat('a', 301)
          products_warranty_range         | products SET warranty_months = 0
          products_warranty_range         | products SET warranty_months = 241
          products_pieces_range           | products SET pieces = 0
          products_pieces_range           | products SET pieces = 1001
          products_hsn_code_form          | products SET hsn_code = '85171'
          products_gst_rate_range         | products SET gst_rate_bps = -1
          products_gst_rate_range         | products SET gst_rate_bps = 4001
          products_category_fk            | products SET category_id = uuidv7()
          products_brand_fk               | products SET brand_id = uuidv7()
          products_status_known           | products SET status = 'SOLD' WHERE status = 'PUBLISHED'
          products_published_once         | products SET status = 'ARCHIVED' WHERE status = 'DRAFT'
          products_published_is_complete  | products SET hsn_code = NULL WHERE status = 'PUBLISHED'
          products_published_is_complete  | products SET gst_rate_bps = NULL WHERE status = 'PUBLISHED'
          products_published_is_complete  | products SET country_of_origin = NULL WHERE status = 'PUBLISHED'
          products_published_is_complete  | products SET maker = NULL WHERE status = 'PUBLISHED'
          skus_code_uq                    | skus SET code = 'A56'
          skus_code_form                  | skus SET code = 'a56'
          skus_code_length                | skus SET code = repeat('A', 41)
          skus_price_range                | skus SET price_paise = 0
          skus_price_range                | skus SET price_paise = mrp_paise + 1
          skus_weight_range               | skus SET weight_grams = 0
          skus_weight_range               | skus SET weight_grams = 100001
          skus_position_uq                | skus SET position = 1
          skus_product_fk                 | skus SET product_id = uuidv7()
          sku_options_field_fk            | sku_options SET field_id = uuidv7()
          product_specs_field_fk          | product_specs SET field_id = uuidv7()
          product_specs_one_value         | product_specs SET text = NULL
          product_specs_one_value         | product_specs SET number = 1
          product_specs_text_length       | product_specs SET text = ''
          product_specs_text_length       | product_specs SET text = repeat('a', 201)
          product_pictures_product_fk     | product_pictures SET product_id = uuidv7()
          product_pictures_pkey           | product_pictures SET position = 1
          product_pictures_position_range | product_pictures SET position = 0 WHERE position = 1
          product_pictures_position_range | product_pictures SET position = 13 WHERE position = 1
          product_pictures_once           | product_pictures SET picture_id = '00000000-0000-7000-8000-000000000000'
          product_pictures_alt_length     | product_pictures SET alt = ''
          product_pictures_alt_length     | product_pictures SET alt = repeat('a', 201)
          product_pictures_field_fk       | product_pictures SET field_id = uuidv7(), value = 'Blue'
          product_pictures_some_versions  | product_pictures SET value = 'Blue'
          product_pictures_some_versions  | product_pictures SET field_id = uuidv7()
          """,
      quoteCharacter = '"')
  void theDatabaseRefusesWhatOurCodeMustNotSend(String rule, String change) {
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    done(describe(id, Map.of("field", chip, "text", "Exynos 1580")));
    String colour = variantField("Black", "Blue");
    done(addSku(id, sku("A56-BLUE", 100, Map.of(colour, "Blue"))));
    done(shelf.illustrate(id, shown(shelf.picture(), "Front"), shown(shelf.picture(), "Back")));
    shelf.product(form("Galaxy A36", phones, samsung));

    assertThatThrownBy(() -> database.update("UPDATE catalog." + change))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  @Test
  void aCategoryOrBrandThatIsGoneIsNamed() {
    String gone = "00000000-0000-7000-8000-000000000000";

    assertThat(browser.post(PRODUCTS, form("Galaxy A56", gone, samsung)).code())
        .isEqualTo("category_not_found");
    assertThat(browser.post(PRODUCTS, form("Galaxy A56", phones, gone)).code())
        .isEqualTo("brand_not_found");
  }

  @ParameterizedTest
  @CsvSource({"3499901, price_above_mrp", "0, validation_failed"})
  void aPriceIsAboveZeroAndNeverAboveTheMrp(long price, String code) {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    var wrong = sku("A56", price, Map.of());

    Answer added = addSku(id, wrong);
    assertThat(shelf.read(id).required("skus")).isEmpty();
    done(addSku(id, sku("A56", 34_999_00, Map.of())));
    Answer changed = changeSku(id, 0, wrong);

    for (Answer answer : List.of(added, changed)) {
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo(code);
    }
    assertThat(priceOf(id, 0)).isEqualTo(34_999_00);
  }

  @ParameterizedTest
  @CsvSource({
    "code,        A 56, invalid_format",
    "code,        '',   required",
    "mrpPaise,    0,    out_of_range",
    "weightGrams, 0,    out_of_range"
  })
  void aVersionThatCannotBeIsRefusedAtItsField(String field, String value, String code) {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    var sku = sku("A56", 100, Map.of());
    sku.put(field, asSent(field, value));

    assertRefusedAt(field, code, addSku(id, sku));
  }

  @Test
  void theShopHasEachCodeOnce() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    String other = shelf.product(form("Galaxy A36", phones, samsung));
    var taken = sku(" a56 ", 100, Map.of());
    done(addSku(id, taken));
    assertThat(shelf.read(id).required("skus").get(0).required("code").asString())
        .isEqualTo("A56");

    assertThat(addSku(other, taken).code()).isEqualTo("sku_code_exists");
    done(addSku(other, sku("A36", 100, Map.of())));
    assertThat(changeSku(other, 0, taken).code()).isEqualTo("sku_code_exists");
    assertThat(shelf.read(other).required("skus").get(0).required("code").asString())
        .isEqualTo("A36");
  }

  @Test
  void aVersionIsReachedOnlyThroughItsProduct() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    String other = shelf.product(form("Galaxy A36", phones, samsung));
    done(addSku(id, sku("A56", 100, Map.of())));
    done(addSku(other, sku("A36", 100, Map.of())));
    String ofTheOther = "/skus/" + shelf.skuOf(other, 0);

    assertThat(browser.put(shelf.change(id, ofTheOther), sku("A36", 200, Map.of())).code())
        .isEqualTo("sku_not_found");
    assertThat(browser.delete(shelf.change(id, ofTheOther)).code()).isEqualTo("sku_not_found");
    assertThat(priceOf(other, 0)).isEqualTo(100);
  }

  @Test
  void eachVersionMakesOneChoiceForEachSpecificationOfItsKind() {
    String colour = variantField("Black", "Blue");
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(addSku(id, sku("A56-BLACK", 100, Map.of(colour, "Black"))));

    assertThat(addSku(id, sku("A56-2", 100, Map.of(colour, "Black"))).code())
        .isEqualTo("sku_exists");
    for (Map<String, String> wrong :
        List.of(
            Map.of(colour, "Red"), Map.<String, String>of(), Map.of(colour, "Blue", chip, "A"))) {
      assertThat(addSku(id, sku("A56-2", 100, wrong)).code()).isEqualTo("sku_options_wrong");
    }
    done(addSku(id, sku("A56-BLUE", 200, Map.of(colour, "Blue"))));

    JsonNode skus = shelf.read(id).required("skus");
    assertThat(skus).hasSize(2);
    JsonNode second = skus.get(1);
    assertThat(second.required("code").asString()).isEqualTo("A56-BLUE");
    assertThat(second.required("pricePaise").asLong()).isEqualTo(200);
    assertThat(second.required("options").required(colour).asString()).isEqualTo("Blue");
    // The same choice again is no other version when it is the version itself.
    done(changeSku(id, 1, sku("A56-BLUE", 300, Map.of(colour, "Blue"))));
    assertThat(priceOf(id, 1)).isEqualTo(300);
    assertThat(changeSku(id, 1, sku("A56-BLUE", 300, Map.of(colour, "Black"))).code())
        .isEqualTo("sku_exists");
  }

  @Test
  void whatIsKnownComesBackInTheOrderOfTheFields() {
    String size = shelf.field(phones, "NUMBER", "Display size", Map.of("unit", "inches"));
    String fiveG = shelf.field(phones, "YES_NO", "5G", Map.of());
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String id = shelf.product(form("Galaxy A56", phones, samsung));

    done(
        describe(
            id,
            Map.of("field", chip, "text", "Exynos 1580"),
            Map.of("field", size, "number", "6.70"),
            Map.of("field", fiveG, "yesNo", false)));

    assertThat(shelf.read(id).required("specifications").toString())
        .isEqualTo(
            """
            [{"field":"%s","text":null,"number":6.7,"yesNo":null},\
            {"field":"%s","text":null,"number":null,"yesNo":false},\
            {"field":"%s","text":"Exynos 1580","number":null,"yesNo":null}]"""
                .formatted(size, fiveG, chip));
    done(describe(id, Map.of("field", chip, "text", "Exynos 1580")));
    assertThat(shelf.read(id).required("specifications")).hasSize(1);
  }

  @Test
  void aValueFitsTheKindOfItsField() {
    String size = shelf.field(phones, "NUMBER", "Display size", Map.of());
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String panel = shelf.field(phones, "CHOICE", "Panel", Map.of("choices", List.of("LCD", "OLED")));
    String fiveG = shelf.field(phones, "YES_NO", "5G", Map.of());
    String colour =
        shelf.field(phones, "CHOICE", "Colour", Map.of("choices", List.of("Red"), "variant", true));
    String ofAnother = shelf.field(shelf.category("Cables"), "TEXT", "Length", Map.of());
    String id = shelf.product(form("Galaxy A56", phones, samsung));

    for (Map<String, Object> wrong :
        List.<Map<String, Object>>of(
            Map.of("field", size, "text", "6.7"),
            Map.of("field", size),
            Map.of("field", size, "number", 6.7, "text", "6.7"),
            Map.of("field", chip, "yesNo", true),
            Map.of("field", chip, "text", "Exynos", "yesNo", true),
            Map.of("field", fiveG),
            Map.of("field", fiveG, "text", "yes"),
            Map.of("field", panel, "text", "Paper"),
            Map.of("field", colour, "text", "Red"),
            Map.of("field", ofAnother, "text", "1 m"))) {
      assertThat(describe(id, wrong).code()).as(wrong.toString()).isEqualTo("spec_value_wrong");
    }
    var twice = Map.<String, Object>of("field", chip, "text", "Exynos");
    assertThat(describe(id, twice, twice).code()).isEqualTo("spec_value_wrong");
    done(describe(id, Map.of("field", panel, "text", "OLED")));
  }

  @Test
  void aProductIsPublishedOnlyWhenNothingIsMissing() {
    String id =
        shelf.product(Map.of("name", "Galaxy A56", "category", phones, "brand", samsung));

    assertThat(browser.post(shelf.change(id, "/publish"), Map.of()).code())
        .isEqualTo("product_incomplete");
    assertThat(shelf.read(id).required("missing").toString())
        .isEqualTo(
            "[\"HSN_CODE\",\"GST_RATE\",\"COUNTRY_OF_ORIGIN\",\"MAKER\",\"VERSION\",\"PICTURE\"]");

    done(browser.put(shelf.change(id, ""), form("Galaxy A56", phones, samsung)));
    var notSold = sku("A56", 100, Map.of());
    notSold.put("active", false);
    done(addSku(id, notSold));
    assertThat(shelf.read(id).required("missing").toString())
        .isEqualTo("[\"VERSION\",\"PICTURE\"]");
    done(shelf.illustrate(id, shown(shelf.picture(), "Galaxy A56")));
    assertThat(shelf.read(id).required("missing").toString()).isEqualTo("[\"VERSION\"]");
    assertThat(browser.post(shelf.change(id, "/publish"), Map.of()).status()).isEqualTo(409);
    assertThat(shelf.read(id).required("status").asString()).isEqualTo("DRAFT");
    done(changeSku(id, 0, sku("A56", 100, Map.of())));

    done(browser.post(shelf.change(id, "/publish"), Map.of()));
    assertThat(shelf.read(id).required("status").asString()).isEqualTo("PUBLISHED");
  }

  @Test
  void aPublishedProductStaysComplete() {
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    var notSold = sku("A56", 100, Map.of());
    notSold.put("active", false);

    for (String field : List.of("hsnCode", "gstRateBps", "countryOfOrigin", "maker")) {
      var without = form("Galaxy A56", phones, samsung);
      without.remove(field);
      assertThat(browser.put(shelf.change(id, ""), without).code())
          .as(field)
          .isEqualTo("product_incomplete");
      assertThat(shelf.read(id).required(field).isNull()).as(field).isFalse();
    }
    assertThat(shelf.illustrate(id).code()).isEqualTo("product_incomplete");
    assertThat(shelf.read(id).required("pictures")).hasSize(1);
    assertThat(changeSku(id, 0, notSold).code()).isEqualTo("product_incomplete");
    assertThat(shelf.read(id).required("skus").get(0).required("active").asBoolean()).isTrue();

    // Off sale, it may become a draft's equal again.
    done(browser.post(shelf.change(id, "/archive"), Map.of()));
    done(shelf.illustrate(id));
    done(changeSku(id, 0, notSold));
    assertThat(browser.post(shelf.change(id, "/publish"), Map.of()).code())
        .isEqualTo("product_incomplete");
  }

  @Test
  void whatShoppersHaveSeenIsNeverDeleted() {
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    String sku = shelf.skuOf(id, 0);
    assertThat(browser.delete(shelf.change(id, "")).code()).isEqualTo("product_was_shown");

    done(browser.post(shelf.change(id, "/archive"), Map.of()));

    assertThat(browser.delete(shelf.change(id, "")).code()).isEqualTo("product_was_shown");
    assertThat(browser.delete(shelf.change(id, "/skus/" + sku)).code())
        .isEqualTo("product_was_shown");
    assertThat(shelf.read(id).required("status").asString()).isEqualTo("ARCHIVED");
    done(browser.post(shelf.change(id, "/publish"), Map.of()));
  }

  @Test
  void aDraftCanBeDeletedButNotArchived() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    String other = shelf.product(form("Galaxy A36", phones, samsung));
    done(addSku(id, sku("A56", 100, Map.of())));

    assertThat(browser.post(shelf.change(id, "/archive"), Map.of()).code())
        .isEqualTo("product_not_published");
    done(browser.delete(shelf.change(id, "")));
    done(addSku(other, sku("A56", 100, Map.of()))); // Its code is free again.

    assertThat(browser.get(PRODUCTS + "/" + id).code()).isEqualTo("product_not_found");
    assertThat(shelf.read(other).required("name").asString()).isEqualTo("Galaxy A36");
  }

  /** Or the second admin would bring back what the first one has just changed, without seeing it. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    String sku = "/skus/" + shelf.skuOf(id, 0);
    String old = "?version=" + shelf.read(id).required("version").asLong();
    done(browser.put(shelf.change(id, sku), sku("A56", 29_999_00, Map.of())));
    JsonNode now = shelf.read(id);
    String address = PRODUCTS + "/" + id;

    for (Answer late :
        List.of(
            browser.put(address + old, form("Galaxy", phones, samsung)),
            browser.put(address + "/specifications" + old, Map.of("items", List.of())),
            browser.put(address + "/pictures" + old, Map.of("items", List.of())),
            browser.post(address + "/skus" + old, sku("A57", 100, Map.of())),
            browser.put(address + sku + old, sku("A56", 100, Map.of())),
            browser.delete(address + sku + old),
            browser.post(address + "/publish" + old, Map.of()),
            browser.post(address + "/archive" + old, Map.of()),
            browser.delete(address + old))) {
      assertThat(late.status()).isEqualTo(409);
      assertThat(late.code()).isEqualTo("concurrent_update");
    }

    assertThat(shelf.read(id)).isEqualTo(now);
    done(browser.put(shelf.change(id, sku), sku("A56", 100, Map.of())));
    done(browser.put(shelf.change(id, sku), sku("A56", 200, Map.of())));
    assertThat(priceOf(id, 0)).isEqualTo(200);
  }

  /** Another admin, who has the product open too, does not need to load it again for nothing. */
  @Test
  void aSaveWithoutAChangeIsNoNewVersion() {
    String chip = shelf.field(phones, "NUMBER", "Display size", Map.of());
    var size = Map.<String, Object>of("field", chip, "number", 6.7);
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    done(describe(id, size));
    var front = shown(shelf.picture(), "Front");
    var back = shown(shelf.picture(), "Back");
    done(shelf.illustrate(id, front, back));
    JsonNode before = shelf.read(id);

    done(browser.put(shelf.change(id, ""), form("Galaxy A56", phones, samsung)));
    done(changeSku(id, 0, sku("GALAXY-A56", 29_999_00, Map.of())));
    done(describe(id, size));
    done(shelf.illustrate(id, front, back));
    done(browser.post(shelf.change(id, "/publish"), Map.of()));

    assertThat(shelf.read(id)).isEqualTo(before);
  }

  @Test
  void twoAdminsCannotChangeAProductAtTheSameMoment() throws Exception {
    for (int round = 0; round < 10; round++) {
      String id = shelf.product(form("Galaxy " + round, phones, samsung));
      String product = shelf.change(id, "");
      String skus = shelf.change(id, "/skus");
      var renamed = form("Universe " + round, phones, samsung);
      var sku = sku("G-" + round, 100, Map.of());

      List<Answer> answers = atOnce(() -> browser.put(product, renamed), () -> other.post(skus, sku));

      assertOneWon(answers, 204, "concurrent_update");
      boolean isRenamed = shelf.read(id).required("name").asString().startsWith("Universe");
      assertThat(isRenamed).isEqualTo(answers.getFirst().status() == 204);
      assertThat(shelf.read(id).required("skus").isEmpty()).isEqualTo(isRenamed);
    }
  }

  @Test
  void twoAdminsWithTheSameIdeaMakeOneProduct() throws Exception {
    for (int round = 0; round < 10; round++) {
      var form = form("Galaxy " + round, phones, samsung);

      List<Answer> answers =
          atOnce(() -> browser.post(PRODUCTS, form), () -> other.post(PRODUCTS, form));

      assertOneWon(answers, 201, "product_exists");
    }
  }

  @Test
  void twoProductsCannotGetOneNameOrOneCodeAtTheSameMoment() throws Exception {
    for (int round = 0; round < 10; round++) {
      String one = shelf.product(form("One " + round, phones, samsung));
      String two = shelf.product(form("Two " + round, phones, samsung));
      done(addSku(one, sku("ONE-" + round, 100, Map.of())));
      done(addSku(two, sku("TWO-" + round, 100, Map.of())));
      String skuOfOne = shelf.change(one, "/skus/" + shelf.skuOf(one, 0));
      String skuOfTwo = shelf.change(two, "/skus/" + shelf.skuOf(two, 0));
      var sku = sku("SAME-" + round, 100, Map.of());

      assertOneWon(
          atOnce(() -> browser.put(skuOfOne, sku), () -> other.put(skuOfTwo, sku)),
          204,
          "sku_code_exists");

      String productOne = shelf.change(one, "");
      String productTwo = shelf.change(two, "");
      var name = form("Same " + round, phones, samsung);
      assertOneWon(
          atOnce(() -> browser.put(productOne, name), () -> other.put(productTwo, name)),
          204,
          "product_exists");
    }
  }

  @Test
  void aCategoryOrBrandDoesNotGoWhileAProductComes() throws Exception {
    for (int round = 0; round < 10; round++) {
      String category = shelf.category("Category " + round);
      String brand = shelf.brand("Brand " + round);
      var form = form("Product", category, brand);
      String gone = round % 2 == 0 ? Shelf.CATEGORIES + "/" + category : Shelf.BRANDS + "/" + brand;

      List<Answer> answers = atOnce(() -> browser.delete(gone), () -> other.post(PRODUCTS, form));

      assertThat(List.of(answers.get(0).status(), answers.get(1).status()))
          .as("either it is gone, or the product is there")
          .isIn(List.of(204, 404), List.of(409, 201));
    }
  }

  @Test
  void aChoiceDoesNotGoWhileAVersionGetsIt() throws Exception {
    String colour = variantField("Black", "Blue");
    for (int round = 0; round < 10; round++) {
      String id = shelf.product(form("Galaxy " + round, phones, samsung));
      String skus = shelf.change(id, "/skus");
      var blue = sku("BLUE-" + round, 100, Map.of(colour, "Blue"));
      String field = changeOfField(colour);
      var withoutBlue = choices("Colour", List.of("Black"), true);

      List<Answer> answers = atOnce(() -> browser.put(field, withoutBlue), () -> other.post(skus, blue));

      assertThat(List.of(answers.get(0).status(), answers.get(1).status()))
          .as("either the choice is gone, or the version has it")
          .isIn(List.of(204, 400), List.of(409, 204));
      if (answers.get(1).status() == 204) {
        done(browser.delete(shelf.change(id, "")));
      } else {
        done(browser.put(changeOfField(colour), choices("Colour", List.of("Black", "Blue"), true)));
      }
    }
  }

  @Test
  void theCategoryStaysWhileSomethingIsKnownOfIt() {
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String tablets = shelf.category("Tablets");
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(describe(id, Map.of("field", chip, "text", "Exynos 1580")));

    assertThat(browser.put(shelf.change(id, ""), form("Galaxy A56", tablets, samsung)).code())
        .isEqualTo("product_category_fixed");
    done(describe(id));
    String colour = variantField("Black");
    done(addSku(id, sku("A56", 100, Map.of(colour, "Black"))));
    assertThat(browser.put(shelf.change(id, ""), form("Galaxy A56", tablets, samsung)).code())
        .isEqualTo("product_category_fixed");
    done(browser.delete(shelf.change(id, "/skus/" + shelf.skuOf(id, 0))));
    var front = shown(shelf.picture(), "Galaxy A56");
    var black = new HashMap<>(front);
    black.putAll(Map.of("field", colour, "value", "Black"));
    done(shelf.illustrate(id, black));
    assertThat(browser.put(shelf.change(id, ""), form("Galaxy A56", tablets, samsung)).code())
        .isEqualTo("product_category_fixed");
    done(shelf.illustrate(id, front));
    done(browser.put(shelf.change(id, ""), form("Galaxy A56", tablets, samsung)));
    assertThat(shelf.read(id).required("category").asString()).isEqualTo(tablets);
  }

  @Test
  void anAdminFindsProducts() {
    String cables = shelf.category("Cables");
    String boat = shelf.brand("boAt");
    String phone = shelf.publishedProduct("Galaxy A56", phones, samsung);
    var form = form("USB-C cable 100%", cables, boat);
    form.put("modelNumber", "DC-400");
    String cable = shelf.product(form);

    assertThat(found("")).containsExactly(cable, phone);
    assertThat(found("?text=galaxy%20a")).containsExactly(phone);
    assertThat(found("?text=galaxy-a56")).as("the code of a version").containsExactly(phone);
    assertThat(found("?text=dc-4")).as("a part of the model number").containsExactly(cable);
    assertThat(found("?text=100%25")).as("a sign with a meaning in SQL").containsExactly(cable);
    assertThat(found("?text=%25")).containsExactly(cable);
    assertThat(found("?status=DRAFT")).containsExactly(cable);
    assertThat(found("?category=" + phones)).containsExactly(phone);
    assertThat(found("?brand=" + boat)).containsExactly(cable);
    assertThat(found("?size=1&page=2")).containsExactly(phone);

    JsonNode list = new JsonMapper().readTree(browser.get(PRODUCTS + "?size=1&page=2").body());
    assertThat(list.required("totalItems").asInt()).isEqualTo(2);
    assertThat(list.required("totalPages").asInt()).isEqualTo(2);
    JsonNode line = list.required("items").get(0);
    assertThat(line.required("category").asString()).isEqualTo("Phones");
    assertThat(line.required("brand").asString()).isEqualTo("Samsung");
    assertThat(line.required("versions").asInt()).isEqualTo(1);
    assertThat(line.required("lowestPricePaise").asLong()).isEqualTo(29_999_00);
    assertThat(line.required("picture").required("files"))
        .isEqualTo(shelf.read(phone).required("pictures").get(0).required("files"));
    JsonNode draft =
        new JsonMapper().readTree(browser.get(PRODUCTS + "?status=DRAFT").body()).required("items").get(0);
    assertThat(draft.required("versions").asInt()).isZero();
    assertThat(draft.required("lowestPricePaise").isNull()).isTrue();
    assertThat(draft.required("picture").isNull()).as("no picture yet").isTrue();
    for (String wrong : List.of("?page=0", "?size=101", "?status=SOLD", "?brand=boat")) {
      assertThat(browser.get(PRODUCTS + wrong).status()).as(wrong).isEqualTo(400);
    }
  }

  /** The first picture stands in lists, as in the shop. */
  @Test
  void theListShowsTheFirstPicture() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(shelf.illustrate(id, shown(shelf.picture(), "Front"), shown(shelf.picture(), "Back")));
    done(shelf.illustrate(id, shown(shelf.picture(), "Side"), shown(shelf.picture(), "Front again")));

    JsonNode line = new JsonMapper().readTree(browser.get(PRODUCTS).body()).required("items").get(0);

    JsonNode pictures = shelf.read(id).required("pictures");
    assertThat(pictures.get(0).required("alt").asString()).isEqualTo("Side");
    assertThat(line.required("picture").required("files")).isEqualTo(pictures.get(0).required("files"));
    assertThat(line.required("picture").properties()).extracting(Map.Entry::getKey).containsExactly("files");
  }

  @Test
  void theListShowsTheCheapestVersionThatIsSold() {
    String colour = variantField("Black", "Blue", "Red");
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(addSku(id, sku("BLACK", 300, Map.of(colour, "Black"))));
    done(addSku(id, sku("BLUE", 200, Map.of(colour, "Blue"))));
    var notSold = sku("RED", 100, Map.of(colour, "Red"));
    notSold.put("active", false);
    done(addSku(id, notSold));

    JsonNode line = new JsonMapper().readTree(browser.get(PRODUCTS).body()).required("items").get(0);

    assertThat(line.required("versions").asInt()).isEqualTo(2);
    assertThat(line.required("lowestPricePaise").asLong()).isEqualTo(200);
  }

  @Test
  void aCategoryOrBrandWithProductsStays() {
    String chip = shelf.field(phones, "TEXT", "Chip", Map.of());
    String panel = shelf.field(phones, "CHOICE", "Panel", Map.of("choices", List.of("LCD", "OLED")));
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(
        describe(
            id,
            Map.of("field", chip, "text", "Exynos 1580"),
            Map.of("field", panel, "text", "OLED")));
    String category = Shelf.CATEGORIES + "/" + phones;

    assertThat(browser.delete(category).code()).isEqualTo("category_in_use");
    assertThat(browser.delete(Shelf.BRANDS + "/" + samsung).code()).isEqualTo("brand_in_use");
    assertThat(browser.delete(category + "/fields/" + chip).code())
        .isEqualTo("spec_field_in_use");
    for (var refused :
        List.of(choices("Panel", List.of("LCD"), false), choices("Panel", List.of("LCD", "OLED"), true))) {
      assertThat(browser.put(changeOfField(panel), refused).code()).isEqualTo("spec_field_in_use");
    }
    done(browser.put(changeOfField(panel), choices("Panel", List.of("OLED", "AMOLED"), false)));

    done(browser.delete(shelf.change(id, "")));
    done(browser.delete(category + "/fields/" + chip));
    done(browser.delete(category));
    done(browser.delete(Shelf.BRANDS + "/" + samsung));
  }

  @Test
  void whatMakesVersionsStaysWhileAVersionHasIt() {
    String colour = variantField("Black", "Blue");
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    done(addSku(id, sku("A56", 100, Map.of(colour, "Blue"))));

    assertThat(browser.delete(Shelf.CATEGORIES + "/" + phones + "/fields/" + colour).code())
        .isEqualTo("spec_field_in_use");
    for (var refused :
        List.of(
            choices("Colour", List.of("Black"), true),
            choices("Colour", List.of("Black", "Blue"), false))) {
      assertThat(browser.put(changeOfField(colour), refused).code()).isEqualTo("spec_field_in_use");
    }
    done(browser.put(changeOfField(colour), choices("Colour", List.of("Blue"), true)));
  }

  @Test
  void shoppersSeeOnlyCategoriesAndBrandsWithSomethingOnSale() {
    String audio = shelf.category("Audio");
    String earbuds = shelf.categoryInside(audio, "Earbuds");
    String boat = shelf.brand("boAt");
    shelf.product(form("Galaxy A56", phones, samsung));
    Browser shopper = new Browser(port);

    String id = shelf.publishedProduct("Airdopes 141", earbuds, boat);

    assertThat(shopper.get("/api/v1/categories").body())
        .isEqualTo(
            """
            {"items":[{"slug":"audio","name":"Audio","icon":null,"picture":null,"products":1,"inside":[\
            {"slug":"earbuds","name":"Earbuds","products":1}]}]}""");
    assertThat(shopper.get("/api/v1/brands").body())
        .isEqualTo("{\"items\":[{\"slug\":\"boat\",\"name\":\"boAt\"}]}");
    assertThat(shopper.get("/api/v1/brands/samsung").status()).isEqualTo(404);

    done(browser.post(shelf.change(id, "/archive"), Map.of()));
    assertThat(shopper.get("/api/v1/categories").body()).isEqualTo("{\"items\":[]}");
    assertThat(shopper.get("/api/v1/brands/boat").status()).isEqualTo(404);
  }

  @Test
  void everyChangeIsInTheAuditLog() {
    String display = shelf.field(phones, "NUMBER", "Display size", Map.of());
    String fiveG = shelf.field(phones, "YES_NO", "5G", Map.of());
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    var form = form("Galaxy A56 5G", phones, samsung);
    form.put("gstRateBps", 1200);
    form.put("pieces", 2);
    done(browser.put(shelf.change(id, ""), form));
    // Nothing is different afterwards, so nothing is written down.
    done(browser.put(shelf.change(id, ""), form));
    var size = Map.<String, Object>of("field", display, "number", 6.70);
    done(describe(id, size, Map.of("field", fiveG, "yesNo", true)));
    done(describe(id, size, Map.of("field", fiveG, "yesNo", true)));
    done(describe(id));
    done(addSku(id, sku("A56", 100, Map.of())));
    String sku = shelf.skuOf(id, 0);
    done(changeSku(id, 0, sku("A56", 200, Map.of())));
    done(changeSku(id, 0, sku("A56", 200, Map.of())));
    done(browser.delete(shelf.change(id, "/skus/" + sku)));
    done(browser.delete(shelf.change(id, "")));

    List<String> product = AuditLog.of(database, admin, id, 5);
    assertThat(product.get(0)).startsWith("PRODUCT_ADDED ").contains("HSN_CODE null->8517");
    assertThat(product.subList(1, 4))
        .containsExactly(
            "PRODUCT_CHANGED GST_RATE 1800->1200, PIECES 1->2, PRODUCT_NAME Galaxy A56->Galaxy A56 5G",
            "PRODUCT_CHANGED SPEC_VALUES null->Display size: 6.7; 5G: true",
            "PRODUCT_CHANGED SPEC_VALUES Display size: 6.7; 5G: true->null");
    assertThat(product.get(4)).startsWith("PRODUCT_DELETED ").contains("HSN_CODE 8517->null");
    List<String> version = AuditLog.of(database, admin, sku, 3);
    assertThat(version.get(0)).startsWith("SKU_ADDED ").contains("PRICE_PAISE null->100");
    assertThat(version.get(1)).isEqualTo("SKU_CHANGED PRICE_PAISE 100->200");
    assertThat(version.get(2)).startsWith("SKU_DELETED ");
  }

  @Test
  void theAuditLogSaysWhenShoppersSawAProduct() {
    String id = shelf.publishedProduct("Galaxy A56", phones, samsung);
    done(browser.post(shelf.change(id, "/publish"), Map.of())); // It is on sale already.
    done(browser.post(shelf.change(id, "/archive"), Map.of()));
    done(browser.post(shelf.change(id, "/publish"), Map.of()));

    assertThat(AuditLog.of(database, admin, id, 5).subList(2, 5))
        .containsExactly("PRODUCT_PUBLISHED", "PRODUCT_ARCHIVED", "PRODUCT_PUBLISHED");
  }

  private static void assertExists(Answer answer) {
    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("product_exists");
  }

  private static void assertRefusedAt(String field, String code, Answer answer) {
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    JsonNode error = new JsonMapper().readTree(answer.body()).required("errors").required(0);
    assertThat(error.required("field").asString()).isEqualTo(field);
    assertThat(error.required("code").asString()).isEqualTo(code);
  }

  private static void assertOneWon(List<Answer> answers, int status, String refusal) {
    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(status, 409);
    assertThat(answers).extracting(Answer::code).containsExactlyInAnyOrder(null, refusal);
  }

  private long priceOf(String product, int place) {
    return shelf.read(product).required("skus").required(place).required("pricePaise").asLong();
  }

  private Answer addSku(String product, Map<String, Object> sku) {
    return browser.post(shelf.change(product, "/skus"), sku);
  }

  private Answer changeSku(String product, int place, Map<String, Object> sku) {
    return browser.put(shelf.change(product, "/skus/" + shelf.skuOf(product, place)), sku);
  }

  /** A specification of phones that makes versions. */
  private String variantField(String... choices) {
    return shelf.field(
        phones, "CHOICE", "Colour", Map.of("choices", List.of(choices), "variant", true));
  }

  @SafeVarargs
  private Answer describe(String product, Map<String, Object>... values) {
    return browser.put(
        shelf.change(product, "/specifications"), Map.of("items", List.of(values)));
  }

  private static Map<String, Object> choices(String label, List<String> choices, boolean variant) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("kind", "CHOICE", "label", label, "group", "General"));
    form.putAll(Map.of("filterable", false, "comparable", false));
    form.putAll(Map.of("choices", choices, "variant", variant));
    return form;
  }

  /** The address of a change by somebody who has just read this specification of phones. */
  private String changeOfField(String field) {
    String category = Shelf.CATEGORIES + "/" + phones;
    long version =
        new JsonMapper()
            .readTree(browser.get(category).body())
            .required("fields")
            .valueStream()
            .filter(known -> known.required("id").asString().equals(field))
            .findFirst()
            .orElseThrow()
            .required("version")
            .asLong();
    return category + "/fields/" + field + "?version=" + version;
  }

  private List<String> found(String question) {
    Answer answer = browser.get(PRODUCTS + question);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return new JsonMapper()
        .readTree(answer.body())
        .required("items")
        .valueStream()
        .map(item -> item.required("id").asString())
        .toList();
  }

  /** The fields that hold a whole number. The website sends them as numbers, and the API refuses one in quotes. */
  private static final Set<String> WHOLE_NUMBERS =
      Set.of("gstRateBps", "warrantyMonths", "pieces", "mrpPaise", "weightGrams");

  private static Object asSent(String field, String value) {
    return WHOLE_NUMBERS.contains(field) ? (Object) Long.valueOf(value) : value;
  }
}
