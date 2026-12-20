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
import java.util.HashMap;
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

/** Up to four products side by side. */
@IntegrationTest
class ComparisonTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String A56 = "samsung-galaxy-a56";
  private static final String A17 = "samsung-galaxy-a17";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Browser shopper;
  private Shelf shelf;
  private String phones;
  private String samsung;
  private String storage;
  private String size;
  private String fiveG;
  private String a56;
  private String a17;

  /** Both phones say something about a specification that nobody compares, and about one that versions have. */
  @BeforeEach
  void aShopWithTwoPhones() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shopper = new Browser(port);
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    storage =
        comparable(
            "CHOICE", "Storage", Map.of("variant", true, "choices", List.of("128 GB", "256 GB", "512 GB")));
    size = comparable("NUMBER", "Size", Map.of("group", "Display", "unit", "inches"));
    fiveG = comparable("YES_NO", "5G", Map.of());
    String box = shelf.field(phones, "TEXT", "Colour of the box", Map.of());

    a56 = shelf.product(form("Galaxy A56", phones, samsung));
    addVersion(a56, "A56-1", 32_000_00, "256 GB");
    addVersion(a56, "A56-2", 30_000_00, "128 GB");
    say(a56, Map.of("field", size, "number", "6.70"), Map.of("field", box, "text", "White"));
    publish(a56);

    a17 = shelf.product(form("Galaxy A17", phones, samsung));
    addVersion(a17, "A17", 15_000_00, "128 GB");
    say(a17, Map.of("field", size, "number", "6.7"), Map.of("field", fiveG, "yesNo", false));
    publish(a17);
  }

  @Test
  void itShowsTheProductsAsInAListAndInTheOrderOfTheAddress() {
    JsonNode list = read("/api/v1/categories/phones/products").required("items");

    JsonNode one = compare(A56, A17);
    JsonNode other = compare(A17, A56);

    assertThat(one.propertyNames()).containsExactlyInAnyOrder("products", "specifications");
    assertThat(slugs(one)).containsExactly(A56, A17);
    assertThat(slugs(other)).containsExactly(A17, A56);
    // The same card, so the price can never be another one than in the list.
    assertThat(one.required("products").get(0)).isEqualTo(list.get(1));
    assertThat(one.required("products").get(1)).isEqualTo(list.get(0));
    assertThat(one.required("products").get(0).required("pricePaise").asLong()).isEqualTo(30_000_00);
  }

  /**
   * In the order of the category. What nobody said of a product is empty, and what makes versions says all
   * that somebody can buy, in the order of the admin and not in the order in which they were added.
   */
  @Test
  void itSaysWhatEachOneHasOfEverythingThatCanBeCompared() {
    assertThat(compare(A56, A17).required("specifications").toString())
        .isEqualTo(
            """
            [{"group":"General","label":"Storage","kind":"CHOICE","unit":null,\
            "values":[["128 GB","256 GB"],["128 GB"]]},\
            {"group":"Display","label":"Size","kind":"NUMBER","unit":"inches",\
            "values":[["6.7"],["6.7"]]},\
            {"group":"General","label":"5G","kind":"YES_NO","unit":null,\
            "values":[[],["false"]]}]""");
    assertThat(valuesOf("5G", compare(A17, A56))).isEqualTo("[[\"false\"],[]]");
  }

  @Test
  void aVersionThatIsNotSoldAnyMoreSaysNothing() {
    var gone = sku("A56-3", 1_00, Map.of(storage, "512 GB"));
    gone.put("active", false);
    done(admin.post(shelf.change(a56, "/skus"), gone));

    JsonNode compared = compare(A56, A17);

    assertThat(valuesOf("Storage", compared)).isEqualTo("[[\"128 GB\",\"256 GB\"],[\"128 GB\"]]");
    assertThat(compared.required("products").get(0).required("pricePaise").asLong())
        .isEqualTo(30_000_00);
  }

  /** The same choice in two versions, such as two colours of 128 GB, is one thing to say. */
  @Test
  void whatTwoVersionsShareIsSaidOnce() {
    String colour =
        shelf.field(
            phones, "CHOICE", "Colour", Map.of("variant", true, "choices", List.of("Black", "Blue")));
    String id = shelf.product(form("Galaxy S26", phones, samsung));
    for (String one : List.of("Black", "Blue")) {
      done(
          admin.post(
              shelf.change(id, "/skus"),
              sku("S26-" + one.toUpperCase(), 100, Map.of(colour, one, storage, "256 GB"))));
    }
    publish(id);

    assertThat(valuesOf("Storage", compare("samsung-galaxy-s26", A17)))
        .isEqualTo("[[\"256 GB\"],[\"128 GB\"]]");
  }

  /** Somebody can have the address since last month. */
  @Test
  void whatIsNotOnSaleIsLeftOut() {
    shelf.product(form("Galaxy Draft", phones, samsung));
    assertThat(slugs(compare(A56, "samsung-galaxy-draft", "nothing-phone-1", A17)))
        .containsExactly(A56, A17);

    done(admin.post(shelf.change(a17, "/archive"), Map.of()));

    JsonNode compared = compare(A17, A56);
    assertThat(slugs(compared)).containsExactly(A56);
    assertThat(valuesOf("Size", compared)).isEqualTo("[[\"6.7\"]]");
    assertThat(compare(A17).toString()).isEqualTo("{\"products\":[],\"specifications\":[]}");
  }

  @Test
  void theSameProductTwiceIsOneProduct() {
    assertThat(slugs(compare(A56, A17, A56, A17, A56))).containsExactly(A56, A17);
  }

  /** A phone and a cable have no specification in common. */
  @Test
  void itRefusesProductsOfTwoCategories() {
    shelf.publishedProduct("Cable", shelf.categoryInside(phones, "Cables"), samsung);

    Answer answer = shopper.get(addressOf(A56, "samsung-cable"));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("products_not_comparable");
    assertThat(slugs(compare("samsung-cable"))).containsExactly("samsung-cable");
    // What is not on sale has no say in it.
    done(admin.post(shelf.change(a56, "/archive"), Map.of()));
    assertThat(slugs(compare(A56, "samsung-cable"))).containsExactly("samsung-cable");
  }

  @Test
  void itTakesFourAndRefusesFive() {
    Shelf.copy(database, "Galaxy A17", 3);

    assertThat(slugs(compare(A17, A17 + "-1", A17 + "-2", A17 + "-3"))).hasSize(4);
    assertIsRefused(addressOf(A56, A17, A17 + "-1", A17 + "-2", A17 + "-3"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "?product=", "?product=Galaxy", "?product=a%00b", "?product=%27%20OR%20%271%27=%271"})
  void itRefusesWhatNamesNoProduct(String asked) {
    assertIsRefused("/api/v1/compare" + asked);
  }

  @Test
  void itRefusesAnAddressLongerThanAnyProductHas() {
    assertThat(slugs(compare("a".repeat(250)))).isEmpty();
    assertIsRefused(addressOf("a".repeat(251)));
  }

  /** Or four products would be twice as slow as two. */
  @Test
  void fourProductsAskTheDatabaseAsOftenAsTwo() {
    var compared = new ArrayList<JsonNode>();
    long few = statements.causedBy(() -> compared.add(compare(A56, A17)), "catalog", "media");

    Shelf.copy(database, "Galaxy A17", 2);
    for (int number = 0; number < 20; number++) {
      comparable("TEXT", "Fact " + number, Map.of());
    }
    long many =
        statements.causedBy(
            () -> compared.add(compare(A56, A17, A17 + "-1", A17 + "-2")), "catalog", "media");

    assertThat(compared.getLast().required("products")).hasSize(4);
    assertThat(compared.getLast().required("specifications")).hasSize(23);
    assertThat(many).isEqualTo(few).isBetween(4L, 6L);
  }

  private void assertIsRefused(String address) {
    Answer answer = shopper.get(address);
    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
  }

  private String comparable(String kind, String label, Map<String, Object> more) {
    var field = new HashMap<String, Object>(Map.of("comparable", true));
    field.putAll(more);
    return shelf.field(phones, kind, label, field);
  }

  private void addVersion(String product, String code, long pricePaise, String size) {
    done(admin.post(shelf.change(product, "/skus"), sku(code, pricePaise, Map.of(storage, size))));
  }

  @SafeVarargs
  private void say(String product, Map<String, Object>... specifications) {
    done(
        admin.put(
            shelf.change(product, "/specifications"), Map.of("items", List.of(specifications))));
  }

  private void publish(String product) {
    done(shelf.illustrate(product, shown(shelf.picture(), "From the front")));
    done(admin.post(shelf.change(product, "/publish"), Map.of()));
  }

  private static String valuesOf(String label, JsonNode compared) {
    return compared
        .required("specifications")
        .valueStream()
        .filter(row -> row.required("label").asString().equals(label))
        .findFirst()
        .orElseThrow()
        .required("values")
        .toString();
  }

  private static List<String> slugs(JsonNode compared) {
    return compared
        .required("products")
        .valueStream()
        .map(product -> product.required("slug").asString())
        .toList();
  }

  private static String addressOf(String... products) {
    return "/api/v1/compare?product=" + String.join("&product=", products);
  }

  private JsonNode compare(String... products) {
    return read(addressOf(products));
  }

  private JsonNode read(String address) {
    Answer answer = shopper.get(address);
    assertThat(answer.status()).as(address + " " + answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
