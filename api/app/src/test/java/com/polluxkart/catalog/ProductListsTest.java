package com.polluxkart.catalog;

import static com.polluxkart.catalog.Shelf.done;
import static com.polluxkart.catalog.Shelf.form;
import static com.polluxkart.catalog.Shelf.shown;
import static com.polluxkart.catalog.Shelf.sku;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What shoppers find in the list of a category or of a brand. */
@IntegrationTest
class ProductListsTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String PHONES = "/api/v1/categories/phones/products";
  private static final String SAMSUNG = "/api/v1/brands/samsung/products";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Browser shopper;
  private Shelf shelf;
  private String phones;
  private String samsung;
  private String onePlus;
  private String colour;
  private String storage;
  private String size;
  private String fiveG;

  /** Four phones, the oldest first. Each differs from the others in more than one thing. */
  @BeforeEach
  void aShopWithFourPhones() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shopper = new Browser(port);
    shelf = new Shelf(admin);
    phones = shelf.category("Phones");
    samsung = shelf.brand("Samsung");
    onePlus = shelf.brand("OnePlus");
    colour = choice(phones, "Colour", true, "Green, matte", "Black", "Blue");
    storage = choice(phones, "Storage", true, "128 GB", "256 GB");
    size = shelf.field(phones, "NUMBER", "Display size", Map.of("filterable", true, "unit", "inches"));
    fiveG = shelf.field(phones, "YES_NO", "5G", Map.of("filterable", true));

    sell(
        phone("Galaxy A56", samsung, "IN"),
        List.of(number(size, 6.7), yesNo(fiveG, true)),
        version("A56-1", 30_000_00, "Black", "128 GB"),
        version("A56-2", 33_000_00, "Blue", "256 GB"));
    sell(
        phone("Galaxy A17", samsung, "VN"),
        List.of(number(size, 10.5), yesNo(fiveG, false)),
        version("A17-1", 15_000_00, "Blue", "128 GB"));
    sell(
        phone("Nord 5", onePlus, "KR"),
        List.of(number(size, 6.7), yesNo(fiveG, true)),
        version("N5-1", 32_000_00, "Black", "256 GB"),
        version("N5-2", 28_000_00, "Green, matte", "128 GB"));
    sell(
        phone("Nord CE", onePlus, "IN"),
        List.of(number(size, 9)),
        version("CE-1", 20_000_00, "Blue", "128 GB"));
  }

  @Test
  void aListBeginsWithTheNewest() {
    JsonNode list = read(PHONES);

    assertThat(names(list)).containsExactly("Nord CE", "Nord 5", "Galaxy A17", "Galaxy A56");
    assertThat(list.required("page").asInt()).isEqualTo(1);
    assertThat(list.required("size").asInt()).isEqualTo(24);
    assertThat(list.required("totalItems").asInt()).isEqualTo(4);
    assertThat(list.required("totalPages").asInt()).isEqualTo(1);
  }

  @Test
  void aCardHoldsWhatAShopperSeesAndNothingElse() {
    JsonNode card = card(read(PHONES), "Galaxy A56");

    assertThat(card.propertyNames())
        .containsExactlyInAnyOrder(
            "slug",
            "name",
            "brand",
            "countryOfOrigin",
            "picture",
            "pricePaise",
            "severalPrices",
            "mrpPaise",
            "discountPercent");
    assertThat(card.required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertThat(card.required("brand").asString()).isEqualTo("Samsung");
    assertThat(card.required("countryOfOrigin").asString()).isEqualTo("IN");
    assertThat(card.required("pricePaise").asLong()).isEqualTo(30_000_00);
    assertThat(card.required("severalPrices").asBoolean()).isTrue();
    assertThat(card.required("mrpPaise").asLong()).isEqualTo(34_999_00);
    // 14.28%, and 14.9% would be 14 too.
    assertThat(card.required("discountPercent").asInt()).isEqualTo(14);
    assertThat(card.required("picture").propertyNames()).containsExactlyInAnyOrder("files", "alt");
    assertThat(card.required("picture").required("alt").asString()).isEqualTo("Galaxy A56, front");
    assertThat(card.required("picture").required("files")).hasSize(3);
    assertThat(card(read(PHONES), "Nord CE").required("severalPrices").asBoolean()).isFalse();
  }

  /** One value, two of one filter, two filters, and a wish that no single version fulfils. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "-",
      value = {
        "brand=samsung                                   | Galaxy A17, Galaxy A56",
        "brand=samsung&brand=oneplus                     | Nord CE, Nord 5, Galaxy A17, Galaxy A56",
        "country=IN                                      | Nord CE, Galaxy A56",
        "country=VN&country=KR                           | Nord 5, Galaxy A17",
        "category=phones                                 | Nord CE, Nord 5, Galaxy A17, Galaxy A56",
        "spec=colour:Blue                                | Nord CE, Galaxy A17, Galaxy A56",
        "spec=colour:Green, matte                        | Nord 5",
        "spec=colour:Green, matte&spec=colour:Blue       | Nord CE, Nord 5, Galaxy A17, Galaxy A56",
        "spec=display-size:6.7                           | Nord 5, Galaxy A56",
        "spec=display-size:9                             | Nord CE",
        "spec=5g:true                                    | Nord 5, Galaxy A56",
        "spec=5g:false                                   | Galaxy A17",
        "minPricePaise=2800000                           | Nord 5, Galaxy A56",
        "maxPricePaise=2000000                           | Nord CE, Galaxy A17",
        "minPricePaise=2000000&maxPricePaise=2800000     | Nord CE, Nord 5",
        "brand=samsung&country=IN                        | Galaxy A56",
        "brand=oneplus&spec=5g:true&maxPricePaise=3000000| Nord 5",
        "spec=colour:Blue&spec=storage:256 GB            | Galaxy A56",
        "spec=colour:Black&spec=storage:256 GB           | Nord 5",
        "spec=colour:Black&maxPricePaise=2900000         | -",
        "spec=colour:Green, matte&spec=storage:256 GB    | -",
      })
  void filtersLeaveWhatFitsAllOfThem(String filters, String expected) {
    JsonNode list = read(PHONES + "?" + encoded(filters));

    assertThat(String.join(", ", names(list))).isEqualTo(expected == null ? "" : expected);
    assertThat(list.required("totalItems").asInt()).isEqualTo(names(list).size());
  }

  /** The shopper pays for the version that they filtered for, not for a cheaper one in black. */
  @Test
  void thePriceIsThatOfTheVersionsThatFit() {
    JsonNode blue = card(read(PHONES + "?spec=colour:Blue"), "Galaxy A56");
    assertThat(blue.required("pricePaise").asLong()).isEqualTo(33_000_00);
    assertThat(blue.required("severalPrices").asBoolean()).isFalse();
    assertThat(blue.required("discountPercent").asInt()).isEqualTo(5);

    JsonNode above = card(read(PHONES + "?minPricePaise=2900000"), "Nord 5");
    assertThat(above.required("pricePaise").asLong()).isEqualTo(32_000_00);
  }

  @Test
  void thePictureIsThatOfTheChosenColour() {
    String id = sell(phone("Nord 6", onePlus, "IN"), List.of(), version("N6", 100, "Blue", "128 GB"));
    var front = shown(shelf.picture(), "Nord 6, front");
    var blue = shown(shelf.picture(), "Nord 6 in blue");
    blue.putAll(Map.of("field", colour, "value", "Blue"));
    done(shelf.illustrate(id, front, blue));

    assertThat(alt(read(PHONES), "Nord 6")).isEqualTo("Nord 6, front");
    assertThat(alt(read(PHONES + "?spec=colour:Blue"), "Nord 6")).isEqualTo("Nord 6 in blue");
    assertThat(alt(read(PHONES + "?spec=storage:128%20GB"), "Nord 6")).isEqualTo("Nord 6, front");
  }

  @Test
  void aListOffersWhatItsProductsHave() {
    JsonNode filters = read(PHONES).required("filters");

    assertThat(filters.required("price").toString())
        .isEqualTo("{\"lowestPaise\":1500000,\"highestPaise\":3300000}");
    assertThat(filters.required("brands").toString())
        .isEqualTo(
            """
            [{"slug":"oneplus","name":"OnePlus","products":2},\
            {"slug":"samsung","name":"Samsung","products":2}]""");
    assertThat(filters.required("categories").toString())
        .isEqualTo("[{\"slug\":\"phones\",\"name\":\"Phones\",\"products\":4}]");
    // By their names: India, South Korea, Vietnam.
    assertThat(filters.required("countries").toString())
        .isEqualTo(
            """
            [{"value":"IN","products":2},{"value":"KR","products":1},{"value":"VN","products":1}]""");
    // Choices in the order of the admin, numbers by size, and yes before no.
    assertThat(filters.required("specs").toString())
        .isEqualTo(
            """
            [{"key":"colour","label":"Colour","kind":"CHOICE","unit":null,"choices":[\
            {"value":"Green, matte","products":1},{"value":"Black","products":2},\
            {"value":"Blue","products":3}]},\
            {"key":"storage","label":"Storage","kind":"CHOICE","unit":null,"choices":[\
            {"value":"128 GB","products":4},{"value":"256 GB","products":2}]},\
            {"key":"display-size","label":"Display size","kind":"NUMBER","unit":"inches","choices":[\
            {"value":"6.7","products":2},{"value":"9","products":1},{"value":"10.5","products":1}]},\
            {"key":"5g","label":"5G","kind":"YES_NO","unit":null,"choices":[\
            {"value":"true","products":2},{"value":"false","products":1}]}]""");
  }

  /** Chooses everything that a list offers, one after the other, and looks at what is there. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "brand=samsung",
        "country=IN",
        "spec=colour:Blue",
        "spec=colour:Black&spec=storage:256 GB",
        "brand=oneplus&spec=5g:true",
        "minPricePaise=2000000&maxPricePaise=3000000",
        "spec=colour:Blue&maxPricePaise=2500000",
        "brand=samsung&country=IN&spec=colour:Blue&spec=display-size:6.7&minPricePaise=100",
      })
  void aNumberIsWhatOneSeesAfterChoosing(String filters) {
    List<String> chosen = Stream.of(filters.split("&")).filter(one -> !one.isEmpty()).toList();
    JsonNode list = read(PHONES + "?" + encoded(filters));

    var found = new TreeMap<String, Integer>();
    for (String choice : numbers(read(PHONES)).keySet()) {
      String others =
          chosen.stream()
              .filter(one -> !filterOf(one).equals(filterOf(choice)))
              .collect(Collectors.joining("&"));
      int there = read(PHONES + "?" + encoded(others + "&" + choice)).required("totalItems").asInt();
      // Nobody is offered a way to an empty list, but can take back what they chose.
      if (there > 0 || chosen.contains(choice)) {
        found.put(choice, there);
      }
    }
    assertThat(numbers(list)).isEqualTo(found);

    String atAnyPrice =
        chosen.stream().filter(one -> !one.contains("Price")).collect(Collectors.joining("&"));
    JsonNode cheapest = read(PHONES + "?sort=price_asc&" + encoded(atAnyPrice));
    assertThat(list.required("filters").required("price").required("lowestPaise"))
        .isEqualTo(cheapest.required("items").get(0).required("pricePaise"));
  }

  @Test
  void whatIsChosenStaysAlsoWhenItLeadsToNothing() {
    JsonNode filters =
        read(PHONES + "?brand=samsung&country=KR&spec=colour:Black").required("filters");

    assertThat(filters.required("brands").toString())
        .isEqualTo(
            """
            [{"slug":"oneplus","name":"OnePlus","products":1},\
            {"slug":"samsung","name":"Samsung","products":0}]""");
    assertThat(filters.required("countries").toString())
        .isEqualTo("[{\"value\":\"IN\",\"products\":1},{\"value\":\"KR\",\"products\":0}]");
    assertThat(filters.required("price").isNull()).isTrue();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "newest     | Nord CE, Nord 5, Galaxy A17, Galaxy A56",
        "price_asc  | Galaxy A17, Nord CE, Nord 5, Galaxy A56",
        "price_desc | Galaxy A56, Nord 5, Nord CE, Galaxy A17",
        // India, South Korea, Vietnam, and not IN, KR, VN by chance: see the next test.
        "country    | Nord CE, Galaxy A56, Nord 5, Galaxy A17",
      })
  void aListCanBeSorted(String sort, String expected) {
    assertThat(String.join(", ", names(read(PHONES + "?sort=" + sort)))).isEqualTo(expected);
  }

  /** CH comes before CN as a code, but China before Switzerland as a name. */
  @Test
  void countriesAreSortedByTheirEnglishNames() {
    sell(phone("Alp", onePlus, "CH"), List.of(), version("ALP", 100, "Blue", "128 GB"));
    sell(phone("Wall", onePlus, "CN"), List.of(), version("WALL", 100, "Blue", "128 GB"));

    JsonNode list = read(PHONES + "?sort=country");

    assertThat(names(list))
        .containsExactly("Wall", "Nord CE", "Galaxy A56", "Nord 5", "Alp", "Galaxy A17");
    assertThat(list.required("filters").required("countries").valueStream())
        .extracting(country -> country.required("value").asString())
        .containsExactly("CN", "IN", "KR", "CH", "VN");
  }

  @Test
  void sortingByPriceLooksAtThePriceThatIsShown() {
    // Without the filter, Nord 5 is cheaper than Galaxy A56.
    assertThat(names(read(PHONES + "?sort=price_asc&spec=storage:256%20GB")))
        .containsExactly("Nord 5", "Galaxy A56");
    assertThat(names(read(PHONES + "?sort=price_asc&spec=colour:Black")))
        .containsExactly("Galaxy A56", "Nord 5");
  }

  @Test
  void pagesShowEachProductOnce() {
    copyOf("Nord CE", 30); // All with one price, one country and one day.

    for (String sort : List.of("newest", "price_asc", "price_desc", "country")) {
      var seen = new ArrayList<String>();
      for (int page = 1; page <= 5; page++) {
        JsonNode list = read(PHONES + "?size=7&sort=" + sort + "&page=" + page);
        assertThat(list.required("totalItems").asInt()).isEqualTo(34);
        assertThat(list.required("totalPages").asInt()).isEqualTo(5);
        seen.addAll(names(list));
      }
      assertThat(seen).as(sort).hasSize(34).doesNotHaveDuplicates();
    }
    JsonNode behindTheLast = read(PHONES + "?size=7&page=6");
    assertThat(names(behindTheLast)).isEmpty();
    assertThat(behindTheLast.required("totalItems").asInt()).isEqualTo(34);
  }

  @Test
  void onlyWhatIsOnSaleIsThere() {
    String nokia = shelf.brand("Nokia");
    shelf.product(phone("Draft", nokia, "FI"));
    String archived =
        sell(phone("Old", nokia, "FI"), List.of(), version("OLD", 100, "Black", "128 GB"));
    done(admin.post(shelf.change(archived, "/archive"), Map.of()));
    var notSold = version("CE-2", 100, "Green, matte", "256 GB");
    notSold.put("active", false);
    String nord =
        database.queryForObject(
            "SELECT cast(id AS text) FROM catalog.products WHERE name = 'Nord CE'", String.class);
    done(admin.post(shelf.change(nord, "/skus"), notSold));

    JsonNode list = read(PHONES + "?brand=nokia&country=FI");
    assertThat(names(list)).isEmpty();
    assertThat(list.toString()).doesNotContainIgnoringCase("nokia").doesNotContain("FI");
    JsonNode all = read(PHONES);
    assertThat(names(all)).hasSize(4);
    assertThat(all.required("filters").required("price").required("lowestPaise").asLong())
        .isEqualTo(15_000_00);
    assertThat(card(all, "Nord CE").required("pricePaise").asLong()).isEqualTo(20_000_00);
    assertThat(names(read(PHONES + "?spec=colour:Green,%20matte"))).containsExactly("Nord 5");
    assertThat(shopper.get("/api/v1/brands/nokia/products").code()).isEqualTo("brand_not_found");
  }

  @Test
  void aBrandHasTheSameList() {
    String cables = shelf.category("Cables");
    shelf.publishedProduct("Cable", cables, samsung);

    JsonNode list = read(SAMSUNG);

    assertThat(names(list)).containsExactly("Cable", "Galaxy A17", "Galaxy A56");
    JsonNode filters = list.required("filters");
    assertThat(filters.required("categories").toString())
        .isEqualTo(
            """
            [{"slug":"cables","name":"Cables","products":1},\
            {"slug":"phones","name":"Phones","products":2}]""");
    // Two categories have nothing in common that a brand could offer.
    assertThat(filters.required("specs")).isEmpty();
    assertThat(names(read(SAMSUNG + "?category=phones&country=IN&sort=price_asc")))
        .containsExactly("Galaxy A56");
    assertThat(names(read(SAMSUNG + "?spec=colour:Blue"))).isEmpty();
  }

  @Test
  void aCategoryAlsoShowsWhatStandsInsideIt() {
    String audio = shelf.category("Audio");
    String headphones = shelf.categoryInside(audio, "Headphones");
    choice(headphones, "Fit", false, "In ear", "Over ear");
    shelf.publishedProduct("Buds", headphones, samsung);
    shelf.publishedProduct("Speaker", audio, samsung);

    JsonNode list = read("/api/v1/categories/audio/products");

    assertThat(names(list)).containsExactly("Speaker", "Buds");
    assertThat(list.required("filters").required("categories")).hasSize(2);
    assertThat(names(read("/api/v1/categories/audio/products?category=headphones")))
        .containsExactly("Buds");
    assertThat(names(read("/api/v1/categories/headphones/products"))).containsExactly("Buds");
  }

  @Test
  void aListThatNobodyCanFillIsNotFound() {
    shelf.category("Cables");

    for (String missing : List.of("cables", "acme", "PHONES")) {
      Answer answer = shopper.get("/api/v1/categories/" + missing + "/products");
      assertThat(answer.status()).as(missing).isEqualTo(404);
      assertThat(answer.code()).isEqualTo("category_not_found");
    }
    assertThat(shopper.get("/api/v1/brands/acme/products").code()).isEqualTo("brand_not_found");
  }

  /** People change addresses by hand, and programs try what breaks. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "brand='; DROP TABLE catalog.products; --",
        "brand=%",
        "brand=samsung\\",
        "brand={samsung}",
        "brand=नोकिया",
        "country=in",
        "country=India",
        "category=cables",
        "spec=colour:blue",
        "spec=colour:Blue, matte",
        "spec=colour::",
        "spec=weight:10",
        "spec=display-size:1e999999999",
        "spec=display-size:6.70",
        "spec=display-size:NaN",
        "spec=5g:yes",
        "minPricePaise=1000000000",
      })
  void whatNobodySellsFindsNothing(String filters) {
    JsonNode list = read(PHONES + "?" + encoded(filters));

    assertThat(names(list)).isEmpty();
    assertThat(list.required("totalItems").asInt()).isZero();
    assertThat(list.required("totalPages").asInt()).isZero();
    assertThat(names(read(PHONES))).hasSize(4);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "brand=",
        "brand=&country=&spec=&minPricePaise=&maxPricePaise=&sort=&page=&size=",
        "colour=Blue",
        "brand=%00",
        "brand=%20samsung%0A&brand=oneplus"
      })
  void whatIsEmptyOrUnknownIsNoFilter(String query) {
    assertThat(names(read(PHONES + "?" + query))).hasSize(4);
  }

  @ParameterizedTest
  @CsvSource({
    "sort=cheapest,       sort,          invalid",
    "page=0,              page,          out_of_range",
    "page=10001,          page,          out_of_range",
    "page=two,            page,          invalid",
    "size=0,              size,          out_of_range",
    "size=101,            size,          out_of_range",
    "minPricePaise=-1,    minPricePaise, out_of_range",
    "maxPricePaise=1.5,   maxPricePaise, invalid",
    "maxPricePaise=99999999999999999999, maxPricePaise, invalid",
    "spec=blue,           spec[0],       invalid_format",
    "spec=:blue,          spec[0],       invalid_format",
    "spec=colour:,        spec[0],       invalid_format",
  })
  void whatCannotBeReadIsRefusedAtItsField(String query, String field, String code) {
    Answer answer = shopper.get(PHONES + "?" + query);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(JSON.readTree(answer.body()).required("errors").toString())
        .isEqualTo("[{\"field\":\"%s\",\"code\":\"%s\"}]".formatted(field, code));
  }

  @ParameterizedTest
  @CsvSource({"brand, 100", "category, 100", "country, 100"})
  void nobodyCanSendEndlessFilters(String filter, int longest) {
    String good = filter + "=" + "x".repeat(longest);
    assertThat(shopper.get(PHONES + "?" + good).status()).isEqualTo(200);
    assertThat(shopper.get(PHONES + "?" + good + "x").code()).isEqualTo("validation_failed");
    assertThat(shopper.get(PHONES + "?" + many(filter, "x", 50)).status()).isEqualTo(200);
    assertThat(shopper.get(PHONES + "?" + many(filter, "x", 51)).code())
        .isEqualTo("validation_failed");
    assertThat(shopper.get(PHONES + "?" + many("spec", "colour:", 51)).code())
        .isEqualTo("validation_failed");
  }

  @Test
  void theOrderOfTheFiltersChangesNothing() {
    String one = "brand=samsung&brand=oneplus&spec=colour:Blue&spec=5g:true&country=IN&sort=price_asc";
    String other = "sort=price_asc&spec=5g:true&country=IN&spec=colour:Blue&brand=oneplus&brand=samsung";

    assertThat(read(PHONES + "?" + one)).isEqualTo(read(PHONES + "?" + other));
  }

  /** Blue with 128 GB and blue with 256 GB are one blue phone. */
  @Test
  void aProductCountsOnceHoweverManyOfItsVersionsFit() {
    sell(
        phone("Nord 6", onePlus, "KR"),
        List.of(),
        version("N6-1", 100, "Blue", "128 GB"),
        version("N6-2", 200, "Blue", "256 GB"));

    JsonNode list = read(PHONES);

    assertThat(list.required("totalItems").asInt()).isEqualTo(5);
    assertThat(numbers(list))
        .containsEntry("spec=colour:Blue", 4)
        .containsEntry("country=KR", 2)
        .containsEntry("brand=oneplus", 3);
  }

  /** Or the card promises more than a shopper saves. */
  @Test
  void theMrpIsThatOfTheVersionWithThePrice() {
    var cheap = version("N6-1", 18_000_00, "Blue", "128 GB");
    cheap.put("mrpPaise", 20_000_00);
    var dear = version("N6-2", 30_000_00, "Blue", "256 GB");
    dear.put("mrpPaise", 60_000_00);
    sell(phone("Nord 6", onePlus, "IN"), List.of(), dear, cheap);

    JsonNode card = card(read(PHONES), "Nord 6");
    assertThat(card.required("mrpPaise").asLong()).isEqualTo(20_000_00);
    assertThat(card.required("discountPercent").asInt()).isEqualTo(10);

    JsonNode large = card(read(PHONES + "?spec=storage:256%20GB"), "Nord 6");
    assertThat(large.required("mrpPaise").asLong()).isEqualTo(60_000_00);
    assertThat(large.required("discountPercent").asInt()).isEqualTo(50);
  }

  @Test
  void onlyWhatAnAdminMarkedIsAFilter() {
    String sim = shelf.field(phones, "TEXT", "SIM", Map.of());
    sell(
        phone("Nord 6", onePlus, "IN"),
        List.of(Map.of("field", sim, "text", "Nano")),
        version("N6", 100, "Blue", "128 GB"));

    assertThat(read(PHONES).required("filters").toString()).doesNotContain("Nano");
    assertThat(names(read(PHONES + "?spec=sim:Nano"))).isEmpty();
  }

  /** Or the shop becomes slower with each product that an admin adds. */
  @Test
  void aLongListAsksTheDatabaseAsOftenAsAShortOne() {
    for (String list :
        List.of(
            PHONES + "?size=100",
            PHONES + "?size=100&spec=colour:Blue&brand=samsung&brand=oneplus&sort=price_asc",
            SAMSUNG + "?size=100&country=VN")) {
      Shelf.empty(database);
      aShopWithFourPhones();
      var found = new ArrayList<JsonNode>();
      long few = statements.causedBy(() -> found.add(read(list)), "catalog", "media");
      copyOf("Galaxy A17", 296);
      long many = statements.causedBy(() -> found.add(read(list)), "catalog", "media");

      assertThat(names(found.getFirst()).size()).isBetween(1, 4);
      assertThat(names(found.getLast())).hasSize(100);
      assertThat(many).as(list).isEqualTo(few).isBetween(4L, 6L);
    }
  }

  private String choice(String category, String label, boolean variant, String... choices) {
    return shelf.field(
        category,
        "CHOICE",
        label,
        Map.of("filterable", true, "variant", variant, "choices", List.of(choices)));
  }

  private Map<String, Object> phone(String name, String brand, String country) {
    var form = form(name, phones, brand);
    form.put("countryOfOrigin", country);
    return form;
  }

  private Map<String, Object> version(String code, long price, String itsColour, String itsStorage) {
    return sku(code, price, Map.of(colour, itsColour, storage, itsStorage));
  }

  private static Map<String, Object> number(String field, double value) {
    return Map.of("field", field, "number", value);
  }

  private static Map<String, Object> yesNo(String field, boolean value) {
    return Map.of("field", field, "yesNo", value);
  }

  @SafeVarargs
  private String sell(
      Map<String, Object> form, List<Map<String, Object>> specs, Map<String, Object>... versions) {
    String id = shelf.product(form);
    done(admin.put(shelf.change(id, "/specifications"), Map.of("items", specs)));
    for (Map<String, Object> version : versions) {
      done(admin.post(shelf.change(id, "/skus"), version));
    }
    done(shelf.illustrate(id, shown(shelf.picture(), form.get("name") + ", front")));
    done(admin.post(shelf.change(id, "/publish"), Map.of()));
    return id;
  }

  /** A product with one version. Straight into the database, because an admin needs a minute for so many. */
  private void copyOf(String name, int times) {
    database.update(
        """
        WITH original AS (SELECT * FROM catalog.products WHERE name = ?
        ), copy AS (
          INSERT INTO catalog.products
                 (slug, category_id, brand_id, name, hsn_code, gst_rate_bps, country_of_origin, maker,
                  status, created_at, published_at)
          SELECT slug || '-' || number, category_id, brand_id, name || ' ' || number, hsn_code,
                 gst_rate_bps, country_of_origin, maker, status, created_at, published_at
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

  private JsonNode read(String list) {
    Answer answer = shopper.get(list);
    assertThat(answer.status()).as(list + " " + answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<String> names(JsonNode list) {
    return list.required("items")
        .valueStream()
        .map(card -> card.required("name").asString())
        .toList();
  }

  private static JsonNode card(JsonNode list, String name) {
    return list.required("items")
        .valueStream()
        .filter(card -> card.required("name").asString().equals(name))
        .findAny()
        .orElseThrow();
  }

  /** How many products each choice promises, such as 3 for "spec=colour:Blue". */
  private static Map<String, Integer> numbers(JsonNode list) {
    var numbers = new TreeMap<String, Integer>();
    JsonNode filters = list.required("filters");
    BiConsumer<String, JsonNode> add =
        (choice, option) -> numbers.put(choice, option.required("products").asInt());
    filters
        .required("brands")
        .forEach(brand -> add.accept("brand=" + brand.required("slug").asString(), brand));
    filters
        .required("categories")
        .forEach(one -> add.accept("category=" + one.required("slug").asString(), one));
    filters
        .required("countries")
        .forEach(country -> add.accept("country=" + country.required("value").asString(), country));
    for (JsonNode spec : filters.required("specs")) {
      String filter = "spec=" + spec.required("key").asString() + ":";
      spec.required("choices")
          .forEach(choice -> add.accept(filter + choice.required("value").asString(), choice));
    }
    return numbers;
  }

  /** "spec=colour" for "spec=colour:Blue", because two specifications are two filters. */
  private static String filterOf(String choice) {
    return choice.startsWith("spec=")
        ? choice.substring(0, choice.indexOf(':'))
        : choice.substring(0, choice.indexOf('='));
  }

  private static String alt(JsonNode list, String name) {
    return card(list, name).required("picture").required("alt").asString();
  }

  /** "brand=samsung&spec=colour:Green, matte", as it is written in an address. */
  private static String encoded(String filters) {
    return Stream.of(filters.split("&"))
        .filter(one -> !one.isEmpty())
        .map(
            one -> {
              int equals = one.indexOf('=');
              return one.substring(0, equals + 1)
                  + URLEncoder.encode(one.substring(equals + 1), UTF_8);
            })
        .collect(Collectors.joining("&"));
  }

  private static String many(String filter, String value, int times) {
    return IntStream.range(0, times)
        .mapToObj(number -> filter + "=" + value + number)
        .collect(Collectors.joining("&"));
  }
}
