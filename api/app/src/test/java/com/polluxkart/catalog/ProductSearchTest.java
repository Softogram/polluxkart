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
import com.polluxkart.catalog.internal.SearchText;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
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

/** What shoppers find who type something into the search. */
@IntegrationTest
class ProductSearchTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String SEARCH = "/api/v1/search?q=";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Browser admin;
  private Browser shopper;
  private Shelf shelf;
  private String phones;
  private String cases;
  private String power;
  private String samsung;
  private String onePlus;
  private String colour;
  private long price = 20_000_00;

  /** The oldest first. The cases are newer than the phones that they are for. */
  @BeforeEach
  void aShopWithPhonesAndWhatBelongsToThem() {
    Shelf.empty(database);
    admin = people.admin(port).browser();
    shopper = new Browser(port);
    shelf = new Shelf(admin);
    phones = shelf.category("Mobile phones");
    String accessories = shelf.category("Parts & accessories");
    cases = shelf.categoryInside(accessories, "Cases & covers");
    power = shelf.categoryInside(accessories, "Power banks");
    samsung = shelf.brand("Samsung");
    onePlus = shelf.brand("OnePlus");
    String sony = shelf.brand("Sony");
    colour =
        shelf.field(
            phones,
            "CHOICE",
            "Colour",
            Map.of("choices", List.of("Black", "Awesome Olive"), "variant", true));

    sell("Galaxy A56 5G", "SM-A566B/DS", phones, samsung, "A56-BLK", "Black");
    sell("Galaxy A57", null, phones, samsung, "A57-OLV", "Awesome Olive");
    sell("Nord 5", "CPH2707", phones, onePlus, "N5-BLK", "Black");
    sell("WH-1000XM5 Headphones", "WH1000XM5/B", shelf.category("Audio"), sony, "SONY-1", null);
    sell("Powerbank 20000 mAh", null, power, onePlus, "PB-20", null);
    sell("Clear Case for Galaxy A56 (SM-A566B)", null, cases, samsung, "CASE-A56", null);
    sell("Rugged Case for Nord 5", null, cases, samsung, "CASE-N5", null);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "-",
      value = {
        // By the name, whole or the beginning, in any letters and any order.
        "galaxy a57             | Galaxy A57",
        "GALAXY A57             | Galaxy A57",
        "a57 galaxy             | Galaxy A57",
        "gal a57                | Galaxy A57",
        "  galaxy ,  a57  ?     | Galaxy A57",
        "gal\u00e0xy a57             | Galaxy A57",
        "laxy                   | -",
        // With or without a space or a hyphen.
        "a 57                   | Galaxy A57",
        "galaxya57              | Galaxy A57",
        "wh1000xm5              | WH-1000XM5 Headphones",
        "wh-1000 xm5            | WH-1000XM5 Headphones",
        "1000xm5                | WH-1000XM5 Headphones",
        // By the brand, also written in two words.
        "sony                   | WH-1000XM5 Headphones",
        "oneplus nord phone     | Nord 5",
        "one plus nord          | Nord 5",
        "one plus phones        | Nord 5",
        "phone of one plus      | Nord 5",
        // By the model number, which comes before everything else.
        "SM-A566B/DS            | Galaxy A56 5G",
        "sm a566b               | Galaxy A56 5G, Clear Case",
        "sma566b                | Galaxy A56 5G",
        "a566b                  | Galaxy A56 5G, Clear Case",
        "samsung sma566b        | Galaxy A56 5G",
        "cph2707                | Nord 5",
        "cph                    | Nord 5",
        "2707                   | Nord 5",
        "707                    | -",
        // By the code of a version, and by its choices.
        "a57-olv                | Galaxy A57",
        "A57OLV                 | Galaxy A57",
        "olive                  | Galaxy A57",
        "samsung black          | Galaxy A56 5G",
        // By the category and the one around it, as one or as many.
        "mobile samsung         | Galaxy A57, Galaxy A56 5G",
        "accessory oneplus      | Powerbank 20000 mAh",
        "power bank             | Powerbank 20000 mAh",
        "powerbanks             | Powerbank 20000 mAh",
        "headphone              | WH-1000XM5 Headphones",
        "cover for nord         | Rugged Case",
        // The phone before its case, although the case is newer.
        "galaxy a56             | Galaxy A56 5G, Clear Case",
        "samsung a56            | Galaxy A56 5G, Clear Case",
        "nord 5                 | Nord 5, Rugged Case",
        "case                   | Rugged Case, Clear Case",
        "cases for the galaxy   | Clear Case",
        // Everything that was typed must fit.
        "sony a56               | -",
        "nord 6                 | -",
      })
  void aShopperFindsWhatTheyTyped(String typed, String expected) {
    JsonNode answer = search(typed);

    assertThat(String.join(", ", names(answer))).isEqualTo(expected == null ? "" : expected);
    assertThat(answer.required("correctedTo").isNull()).isTrue();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "samsnug a57     | samsung a57     | Galaxy A57",
        "Samsug A57      | samsung A57     | Galaxy A57",
        "galxy a57       | galaxy a57      | Galaxy A57",
        "hedphone        | headphones      | WH-1000XM5 Headphones",
        "haedphnes       | headphones      | WH-1000XM5 Headphones",
        "onepls nordd    | oneplus nord    | Nord 5",
      })
  void aMisspelledWordIsReplacedWhenNothingFits(String typed, String meant, String found) {
    JsonNode answer = search(typed);

    assertThat(answer.required("correctedTo").asString()).isEqualTo(meant);
    assertThat(names(answer)).containsExactly(found);
  }

  /** The newest product comes last in each of these, because another one fits better. */
  @Test
  void whatFitsBestComesFirst() {
    sell("Nord 5 Pro", null, phones, onePlus, "N5P", "Black");
    sell("Nord CE 5", null, phones, onePlus, "NCE5", "Black");
    // The whole name, then its beginning, then the words somewhere in the name, then what it is for.
    assertThat(names(search("nord 5")))
        .containsExactly("Nord 5", "Nord 5 Pro", "Nord CE 5", "Rugged Case");

    String others = shelf.category("Others");
    sell("Nord Buds Pro", null, others, onePlus, "NBP", null);
    sell("Nord Mini Projector", null, others, onePlus, "NMP", null);
    assertThat(names(search("pro nord")))
        .containsExactly("Nord Buds Pro", "Nord 5 Pro", "Nord Mini Projector");

    // "Power banks" is only the category of the second one.
    sell("Battery 10000 mAh", null, power, onePlus, "BAT-10", null);
    assertThat(names(search("powe"))).containsExactly("Powerbank 20000 mAh", "Battery 10000 mAh");
  }

  /** Numbers are never repaired: somebody who wants an A58 does not want an A57. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "galaxy a58",
        "toaster",
        "sny", // Too short to guess.
        "smasnugg",
        "xxxxxxxx",
      })
  void whatNobodyCanGuessFindsNothing(String typed) {
    JsonNode answer = search(typed);

    assertThat(names(answer)).isEmpty();
    assertThat(answer.required("correctedTo").isNull()).isTrue();
    assertThat(answer.required("list").required("totalItems").asInt()).isZero();
  }

  /** People type anything, and programs try what breaks. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "'",
        "%",
        "_",
        ".*",
        "\\",
        "|",
        "(((",
        "???",
        "मोबाइल",
        "😀",
        "'; DROP TABLE catalog.products; --",
        "' OR 1=1 --",
        "galaxy%' AND 'x'='x",
        "$1 :joined ?",
      })
  void whatHasNoMeaningFindsNothingAndBreaksNothing(String typed) {
    assertThat(names(search(typed))).isEmpty();
    assertThat(names(search("galaxy a57"))).containsExactly("Galaxy A57");
  }

  @Test
  void whatWasFoundCanBeFilteredCountedAndSorted() {
    JsonNode answer = search("samsung");
    assertThat(names(answer))
        .containsExactly("Rugged Case", "Clear Case", "Galaxy A57", "Galaxy A56 5G");
    JsonNode filters = answer.required("list").required("filters");
    assertThat(filters.required("brands").toString())
        .isEqualTo("[{\"slug\":\"samsung\",\"name\":\"Samsung\",\"products\":4}]");
    assertThat(filters.required("categories").toString())
        .isEqualTo(
            """
            [{"slug":"cases-covers","name":"Cases & covers","products":2},\
            {"slug":"mobile-phones","name":"Mobile phones","products":2}]""");
    // Products of different kinds have nothing in common that a list could offer.
    assertThat(filters.required("specs")).isEmpty();

    String changed = "samsung&category=mobile-phones&sort=price_asc&size=1";
    assertThat(names(read(SEARCH + changed))).containsExactly("Galaxy A56 5G");
    JsonNode second = read(SEARCH + changed + "&page=2");
    assertThat(names(second)).containsExactly("Galaxy A57");
    assertThat(second.required("list").required("totalItems").asInt()).isEqualTo(2);
    assertThat(second.required("list").required("totalPages").asInt()).isEqualTo(2);
    assertThat(names(read(SEARCH + "galaxy%20a56&sort=newest")))
        .containsExactly("Clear Case", "Galaxy A56 5G");
    assertThat(names(read(SEARCH + "samsung&brand=oneplus"))).isEmpty();
  }

  @Test
  void onlyWhatIsOnSaleIsFound() {
    String draft = shelf.product(named("Galaxy Draft", "DRAFT-1", phones, samsung));
    done(admin.post(shelf.change(draft, "/skus"), sku("DR-1", 100, Map.of(colour, "Black"))));
    String archived = sell("Galaxy Old", "OLD-1", phones, samsung, "OLD-SKU", "Black");
    done(admin.post(shelf.change(archived, "/archive"), Map.of()));
    var notSold = sku("HIDDEN-SKU", 100, Map.of(colour, "Awesome Olive"));
    notSold.put("active", false);
    done(admin.post(shelf.change(idOf("Nord 5"), "/skus"), notSold));

    for (String typed : List.of("draft", "DRAFT-1", "galaxy old", "OLD-SKU", "hidden-sku")) {
      assertThat(names(search(typed))).as(typed).isEmpty();
    }
    assertThat(names(search("oneplus olive"))).isEmpty();
    // Nor does a correction give away what is planned.
    assertThat(search("draftt").required("correctedTo").isNull()).isTrue();
  }

  /** The database writes the words down itself, so a changed name cannot be forgotten. */
  @Test
  void aNewNameIsFoundAtOnceAndTheOldOneNoMore() {
    long version =
        database.queryForObject(
            "SELECT version FROM catalog.brands WHERE name = 'Samsung'", Long.class);
    done(
        admin.put(
            Shelf.BRANDS + "/" + samsung + "?version=" + version, Map.of("name", "Samsang")));

    assertThat(names(search("samsang a57"))).containsExactly("Galaxy A57");
    assertThat(search("samsung a57").required("correctedTo").asString()).isEqualTo("samsang a57");
  }

  @Test
  void theDatabaseWritesWordsLikeTheProgram() {
    for (String name :
        List.of(
            "WH-1000XM5", "SM-A566B/DS", "128GB", "iPhone 15 Pro Max", "boAt Airdopes 141", "5G",
            "USB-C 3.2 (Gen2)", "Caf\u00e9 2go", "\u00dcber\u2122",
            "\u0130stanbul 4K", "\u212aelvin", "\ufb01lters \u00bd", "a_b%c", "\u0939 1")) {
      String written =
          database.queryForObject("SELECT catalog.words_of(?)", String.class, name);
      String typed =
          SearchText.of(name).words().stream()
              .map(SearchText.Word::text)
              .collect(Collectors.joining(" "));
      // With a space at both ends, so that a whole word can be told from a beginning.
      assertThat(written).as(name).isEqualTo(" " + typed + " ");
    }
  }

  @ParameterizedTest
  @CsvSource({"'', required", "?q=, required", "?q=%20%09, required", "?q=%00, required"})
  void aSearchForNothingIsRefused(String query, String code) {
    Answer answer = shopper.get("/api/v1/search" + query);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(JSON.readTree(answer.body()).required("errors").toString())
        .isEqualTo("[{\"field\":\"q\",\"code\":\"%s\"}]".formatted(code));
  }

  @Test
  void aSearchIsNotLongerThanAHundredLetters() {
    assertThat(shopper.get(SEARCH + "a".repeat(100)).status()).isEqualTo(200);
    Answer answer = shopper.get(SEARCH + "a".repeat(101));
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.body()).contains("{\"field\":\"q\",\"code\":\"invalid_length\"}");
  }

  /** The shop has ten connections to the database. One that stays taken is missing until a restart. */
  @Test
  void aSearchGivesItsConnectionBack() {
    for (int time = 0; time < 11; time++) {
      assertThat(names(search("toaster"))).isEmpty();
    }
  }

  /** Or the search becomes slower with each product that an admin adds. */
  @Test
  void aLongResultAsksTheDatabaseAsOftenAsAShortOne() {
    List<String> searches = List.of("galaxy&size=100", "galxy&size=100", "toaster&size=100");
    Supplier<List<Long>> questions =
        () ->
            searches.stream()
                .map(one -> statements.causedBy(() -> read(SEARCH + one), "catalog", "media"))
                .toList();

    List<Long> few = questions.get();
    Shelf.copy(database, "Galaxy A57", 297);

    assertThat(names(read(SEARCH + "galaxy&size=100"))).hasSize(100);
    assertThat(questions.get()).isEqualTo(few).allMatch(number -> number <= 8);
  }

  private JsonNode search(String typed) {
    return read(SEARCH + URLEncoder.encode(typed, UTF_8));
  }

  private JsonNode read(String address) {
    Answer answer = shopper.get(address);
    assertThat(answer.status()).as(address + " " + answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Without what stands behind "for", because that makes the tables above hard to read. */
  private static List<String> names(JsonNode answer) {
    return answer
        .required("list")
        .required("items")
        .valueStream()
        .map(card -> card.required("name").asString().replaceFirst(" for .*", ""))
        .toList();
  }

  private static Map<String, Object> named(
      String name, @Nullable String model, String category, String brand) {
    Map<String, Object> form = form(name, category, brand);
    form.put("modelNumber", model);
    return form;
  }

  /** With one version, which costs more than that of the product before. */
  private String sell(
      String name,
      @Nullable String model,
      String category,
      String brand,
      String code,
      @Nullable String chosen) {
    String id = shelf.product(named(name, model, category, brand));
    Map<String, String> options = chosen == null ? Map.of() : Map.of(colour, chosen);
    done(admin.post(shelf.change(id, "/skus"), sku(code, price += 100, options)));
    done(shelf.illustrate(id, shown(shelf.picture(), name + ", front")));
    done(admin.post(shelf.change(id, "/publish"), Map.of()));
    return id;
  }

  private String idOf(String name) {
    return database.queryForObject(
        "SELECT cast(id AS text) FROM catalog.products WHERE name = ?", String.class, name);
  }
}
