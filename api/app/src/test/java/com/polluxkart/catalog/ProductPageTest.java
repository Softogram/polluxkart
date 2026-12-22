package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What a shopper reads about one product. */
@IntegrationTest
class ProductPageTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String GALAXY = "/api/v1/products/samsung-galaxy-a56";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Browser shopper;
  private Shelf shelf;
  private String phones;
  private String samsung;
  private String colour;
  private String size;

  @BeforeEach
  void aShopForPhones() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shopper = new Browser(port);
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    colour = choice("Colour", "Black", "Blue", "Green, matte");
    size = shelf.field(phones, "NUMBER", "Size", Map.of("group", "Display", "unit", "inches"));
  }

  @Test
  void itSaysAllThatAShopperNeedsAndNothingElse() {
    var form = form("Galaxy A56", phones, samsung);
    form.putAll(Map.of("modelNumber", "SM-A566B", "warrantyMonths", 12, "pieces", 2));
    form.put("description", "Bright.\n\n- <b>5G</b>");
    String id = shelf.product(form);
    add(id, sku("A56", 30_000_00, Map.of(colour, "Black")));
    publish(id);

    JsonNode page = read(GALAXY);

    assertThat(page.propertyNames())
        .containsExactlyInAnyOrder(
            "id",
            "slug",
            "name",
            "brand",
            "categories",
            "modelNumber",
            "description",
            "warrantyMonths",
            "pieces",
            "countryOfOrigin",
            "maker",
            "options",
            "versions",
            "pictures",
            "specifications");
    assertThat(page.required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertThat(page.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(page.required("brand").toString())
        .isEqualTo("{\"slug\":\"samsung\",\"name\":\"Samsung\"}");
    assertThat(page.required("modelNumber").asString()).isEqualTo("SM-A566B");
    assertThat(page.required("description").asString()).isEqualTo("Bright.\n\n- <b>5G</b>");
    assertThat(page.required("warrantyMonths").asInt()).isEqualTo(12);
    assertThat(page.required("pieces").asInt()).isEqualTo(2);
    assertThat(page.required("countryOfOrigin").asString()).isEqualTo("IN");
    assertThat(page.required("maker").asString())
        .isEqualTo("Acme Electronics, 1 Example Road, Pune 411001");
    // 14.28%, rounded down. Neither the code of the version nor its tax is anybody's business. Its id is
    // what inventory knows it by, to say whether it is in stock.
    String version =
        database.queryForObject("SELECT id FROM catalog.skus WHERE code = 'A56'", String.class);
    assertThat(page.required("versions").toString())
        .isEqualTo(
            """
            [{"id":"%s","options":{"colour":"Black"},"pricePaise":3000000,"mrpPaise":3499900,"discountPercent":14}]"""
                .formatted(version));
  }

  @Test
  void itNamesTheCategoryAndTheOneAroundIt() {
    String audio = shelf.category("Audio");
    shelf.publishedProduct("Galaxy Buds 4", shelf.categoryInside(audio, "Earbuds"), samsung);
    shelf.publishedProduct("Galaxy Sound", audio, samsung);

    assertThat(read("/api/v1/products/samsung-galaxy-buds-4").required("categories").toString())
        .isEqualTo(
            """
            [{"slug":"audio","name":"Audio"},{"slug":"earbuds","name":"Earbuds"}]""");
    assertThat(read("/api/v1/products/samsung-galaxy-sound").required("categories").toString())
        .isEqualTo("[{\"slug\":\"audio\",\"name\":\"Audio\"}]");
  }

  /** The choices stand in the order of the category, whatever an admin entered first. */
  @Test
  void itOffersOnlyVersionsThatAreSold() {
    String storage = choice("Storage", "128 GB", "256 GB", "512 GB");
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    add(id, sku("A56-1", 300, Map.of(colour, "Green, matte", storage, "256 GB")));
    add(id, sku("A56-2", 100, Map.of(colour, "Black", storage, "128 GB")));
    var gone = sku("A56-3", 200, Map.of(colour, "Blue", storage, "512 GB"));
    gone.put("active", false);
    add(id, gone);
    add(id, sku("A56-4", 100, Map.of(colour, "Black", storage, "256 GB")));
    publish(id);

    JsonNode page = read(GALAXY);

    assertThat(page.required("options").toString())
        .isEqualTo(
            """
            [{"key":"colour","label":"Colour","values":["Black","Green, matte"]},\
            {"key":"storage","label":"Storage","values":["128 GB","256 GB"]}]""");
    // The first one is the one whose price stands on its card. Of two, that is the one that came first.
    assertThat(page.required("versions").valueStream().map(this::priceOf))
        .containsExactly(100L, 100L, 300L);
    assertThat(page.required("versions").get(0).required("options").required("storage").asString())
        .isEqualTo("128 GB");
  }

  /** The versions from before stay on sale, and say nothing about it. */
  @Test
  void aCategoryCanBeginToAskForOneMoreChoice() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    add(id, sku("A56-1", 100, Map.of(colour, "Black")));
    publish(id);
    String storage = choice("Storage", "128 GB", "256 GB");

    assertThat(read(GALAXY).required("options")).hasSize(1);
    add(id, sku("A56-2", 200, Map.of(colour, "Black", storage, "256 GB")));

    JsonNode page = read(GALAXY);
    assertThat(page.required("options").get(1).required("values").toString())
        .isEqualTo("[\"256 GB\"]");
    assertThat(page.required("versions").get(0).required("options").toString())
        .isEqualTo("{\"colour\":\"Black\"}");
  }

  @Test
  void aPictureSaysWhichVersionsItShows() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    add(id, sku("A56", 100, Map.of(colour, "Blue")));
    var blue = shown(shelf.picture(), "Galaxy A56 in blue");
    blue.putAll(Map.of("field", colour, "value", "Blue"));
    done(shelf.illustrate(id, shown(shelf.picture(), "Galaxy A56, the box"), blue));
    done(admin.post(shelf.change(id, "/publish"), Map.of()));

    JsonNode pictures = read(GALAXY).required("pictures");

    assertThat(pictures).hasSize(2);
    JsonNode box = pictures.get(0);
    assertThat(box.propertyNames()).containsExactlyInAnyOrder("files", "preview", "alt", "key", "value");
    assertThat(box.required("alt").asString()).isEqualTo("Galaxy A56, the box");
    assertThat(box.required("files")).hasSize(3);
    JsonNode preview = box.required("preview");
    assertThat(preview.required("address").asString())
        .matches("https://media\\.shop\\.test/[0-9a-f]{64}-preview\\.jpg");
    assertThat(preview.required("width").asInt()).isEqualTo(1200);
    assertThat(preview.required("height").asInt()).isEqualTo(630);
    assertThat(box.required("key").isNull()).isTrue();
    assertThat(box.required("value").isNull()).isTrue();
    assertThat(pictures.get(1).required("alt").asString()).isEqualTo("Galaxy A56 in blue");
    assertThat(pictures.get(1).required("key").asString()).isEqualTo("colour");
    assertThat(pictures.get(1).required("value").asString()).isEqualTo("Blue");
    assertThat(pictures.get(1).required("files")).isNotEqualTo(box.required("files"));
  }

  /** Also what nobody has said, so that the page can say that. What makes versions stands elsewhere. */
  @Test
  void itListsEverySpecificationOfItsCategory() {
    String fiveG = shelf.field(phones, "YES_NO", "5G", Map.of());
    shelf.field(phones, "TEXT", "Chip", Map.of());
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    add(id, sku("A56", 100, Map.of(colour, "Black")));
    done(
        admin.put(
            shelf.change(id, "/specifications"),
            Map.of(
                "items",
                List.of(
                    Map.of("field", fiveG, "yesNo", true),
                    Map.of("field", size, "number", "6.70")))));
    publish(id);

    assertThat(read(GALAXY).required("specifications").toString())
        .isEqualTo(
            """
            [{"group":"Display","label":"Size","kind":"NUMBER","unit":"inches","value":"6.7"},\
            {"group":"General","label":"5G","kind":"YES_NO","unit":null,"value":"true"},\
            {"group":"General","label":"Chip","kind":"TEXT","unit":null,"value":null}]""");
  }

  @Test
  void whatNobodySaidIsNull() {
    shelf.publishedProduct("Galaxy A56", shelf.category("Tablets"), samsung);

    JsonNode page = read(GALAXY);

    for (String unknown : List.of("modelNumber", "description", "warrantyMonths")) {
      assertThat(page.required(unknown).isNull()).as(unknown).isTrue();
    }
    assertThat(page.required("pieces").asInt()).isEqualTo(1);
    assertThat(page.required("options")).isEmpty();
  }

  @Test
  void whatIsNotOnSaleIsNotFound() {
    String id = shelf.publishedProduct("Galaxy A56", shelf.category("Tablets"), samsung);
    shelf.product(form("Galaxy A36", phones, samsung));
    assertThat(shopper.get(GALAXY).status()).isEqualTo(200);

    done(admin.post(shelf.change(id, "/archive"), Map.of()));

    for (String gone : List.of(GALAXY, "/api/v1/products/samsung-galaxy-a36", "/api/v1/products/x")) {
      Answer answer = shopper.get(gone);
      assertThat(answer.status()).as(gone).isEqualTo(404);
      assertThat(answer.code()).as(gone).isEqualTo("product_not_found");
    }
    done(admin.post(shelf.change(id, "/publish"), Map.of()));
    assertThat(shopper.get(GALAXY).status()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(strings = {"SAMSUNG-GALAXY-A56", "samsung-galaxy-a56%20", "'%20OR%20'1'='1", "%00"})
  void anAddressThatNoProductCanHaveFindsNothing(String slug) {
    shelf.publishedProduct("Galaxy A56", shelf.category("Tablets"), samsung);

    assertThat(shopper.get("/api/v1/products/" + slug).status()).isBetween(400, 404);
  }

  /** Or a product with many versions would be slower than one with a single one. */
  @Test
  void aLargeProductAsksTheDatabaseAsOftenAsASmallOne() {
    String id = shelf.product(form("Galaxy A56", phones, samsung));
    add(id, sku("A56-1", 100, Map.of(colour, "Black")));
    publish(id);
    var pages = new ArrayList<JsonNode>();
    long few = statements.causedBy(() -> pages.add(read(GALAXY)), "catalog", "media");

    Shelf.copy(database, "Galaxy A56", 50);
    add(id, sku("A56-2", 200, Map.of(colour, "Blue")));
    add(id, sku("A56-3", 300, Map.of(colour, "Green, matte")));
    done(
        shelf.illustrate(
            id, shown(shelf.picture(), "1"), shown(shelf.picture(), "2"), shown(shelf.picture(), "3")));
    for (int number = 0; number < 20; number++) {
      shelf.field(phones, "TEXT", "Fact " + number, Map.of());
    }
    long many = statements.causedBy(() -> pages.add(read(GALAXY)), "catalog", "media");

    assertThat(pages.getFirst().required("versions")).hasSize(1);
    assertThat(pages.getLast().required("versions")).hasSize(3);
    assertThat(pages.getLast().required("pictures")).hasSize(3);
    assertThat(pages.getLast().required("specifications")).hasSize(21);
    assertThat(many).isEqualTo(few).isBetween(8L, 10L);
  }

  /** A specification of phones that makes versions. */
  private String choice(String label, String... choices) {
    return shelf.field(
        phones, "CHOICE", label, Map.of("variant", true, "choices", List.of(choices)));
  }

  private void add(String product, Map<String, Object> version) {
    done(admin.post(shelf.change(product, "/skus"), version));
  }

  private void publish(String product) {
    done(shelf.illustrate(product, shown(shelf.picture(), "From the front")));
    done(admin.post(shelf.change(product, "/publish"), Map.of()));
  }

  private long priceOf(JsonNode version) {
    return version.required("pricePaise").asLong();
  }

  private JsonNode read(String address) {
    Answer answer = shopper.get(address);
    assertThat(answer.status()).as(address + " " + answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
