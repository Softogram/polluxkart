package com.polluxkart.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.catalog.Shelf;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The wishlist (#129): the products that a signed-in shopper saved, and nobody else's. Every request goes through
 * every filter, with the session cookie and the CSRF token of the shopper, and each change is read back from the
 * table.
 */
@IntegrationTest
class WishlistTest {

  static final String WISHLIST = "/api/v1/wishlist";
  static final String ITEMS = "/api/v1/wishlist/items";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Store store;
  private String a56;
  private String black;
  private Person shopper;

  @BeforeEach
  void aPhoneAndAShopper() {
    store = new Store(people.admin(port).browser(), database);
    database.update("DELETE FROM cart.wishlists");
    black = store.phone("Galaxy A56").getFirst();
    a56 = store.productOf(black, database);
    shopper = people.shopper(port);
  }

  @Test
  void aShopperSavesAProductAndTakesItOutAgain() {
    Answer added = shopper.browser().post(ITEMS, Map.of("product", a56));

    assertThat(added.status()).as(added.body()).isEqualTo(200);
    JsonNode item = itemsOf(added).getFirst();
    assertThat(item.required("product").asString()).isEqualTo(a56);
    assertThat(item.required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertThat(item.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(item.required("brand").asString()).isEqualTo("Samsung");
    assertThat(item.required("onSale").asBoolean()).isTrue();
    assertThat(item.required("pricePaise").asLong()).as("the lower of two prices").isEqualTo(29_999_00);
    assertThat(item.required("mrpPaise").asLong()).isEqualTo(34_999_00);
    assertThat(item.required("discountPercent").asInt()).isEqualTo(14);
    assertThat(item.required("severalPrices").asBoolean()).isTrue();
    assertThat(item.required("onlyVersion").isNull()).as("two versions to choose from").isTrue();
    assertThat(item.required("picture").required("alt").asString()).isEqualTo("Galaxy A56, the box");
    assertThat(item.required("picture").required("files")).isNotEmpty();
    assertThat(rows()).containsExactly(shopper.id() + " " + a56);
    assertThat(read(shopper.browser())).isEqualTo(JSON.readTree(added.body()));

    Answer removed = shopper.browser().delete(ITEMS + "/" + a56);

    assertThat(removed.status()).as(removed.body()).isEqualTo(200);
    assertThat(removed.body()).isEqualTo("{\"items\":[]}");
    assertThat(rows()).isEmpty();
    assertThat(shopper.browser().delete(ITEMS + "/" + a56).status()).as("a second press").isEqualTo(200);
    assertThat(count("cart.wishlists")).as("the wishlist stays, empty").isEqualTo(1);
  }

  @Test
  void aLookWritesNothing() {
    Answer answer = shopper.browser().get(WISHLIST);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"items\":[]}");
    assertThat(shopper.browser().headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
    assertThat(shopper.browser().delete(ITEMS + "/" + a56).status()).isEqualTo(200);
    assertThat(count("cart.wishlists")).isZero();
  }

  @Test
  void theSameProductTwiceIsOneWishInItsFirstPlace() {
    String cover = store.productOf(store.cover("Clear Case"), database);
    Browser browser = shopper.browser();
    assertThat(browser.post(ITEMS, Map.of("product", a56)).status()).isEqualTo(200);
    Instant first = addedAt(a56);
    assertThat(browser.post(ITEMS, Map.of("product", cover)).status()).isEqualTo(200);

    Answer again = browser.post(ITEMS, Map.of("product", a56));

    assertThat(again.status()).isEqualTo(200);
    assertThat(itemsOf(again)).extracting(item -> item.required("product").asString()).containsExactly(cover, a56);
    assertThat(rows()).hasSize(2);
    assertThat(addedAt(a56)).isEqualTo(first);
  }

  @Test
  void itIsTheSameWishlistOnEveryDevice() throws Exception {
    Browser phone = people.anotherDevice(shopper, port);

    List<Answer> both =
        Browser.atOnce(
            () -> shopper.browser().post(ITEMS, Map.of("product", a56)),
            () -> phone.post(ITEMS, Map.of("product", a56)));

    assertThat(both).extracting(Answer::status).containsExactly(200, 200);
    assertThat(rows()).containsExactly(shopper.id() + " " + a56);
    assertThat(itemsOf(phone.get(WISHLIST))).hasSize(1);
    assertThat(phone.delete(ITEMS + "/" + a56).status()).isEqualTo(200);
    assertThat(itemsOf(shopper.browser().get(WISHLIST))).isEmpty();
  }

  @Test
  void aProductWithOneVersionNamesItForTheCart() {
    String sku = store.cover("Clear Case");

    JsonNode item = itemsOf(shopper.browser().post(ITEMS, Map.of("product", store.productOf(sku, database)))).getFirst();

    assertThat(item.required("onlyVersion").asString()).isEqualTo(sku);
    assertThat(item.required("severalPrices").asBoolean()).isFalse();
  }

  @Test
  void aWishThatIsNoLongerSoldStaysWithoutAPrice() {
    shopper.browser().post(ITEMS, Map.of("product", a56));

    store.archive(a56);

    JsonNode item = itemsOf(shopper.browser().get(WISHLIST)).getFirst();
    assertThat(item.required("product").asString()).isEqualTo(a56);
    assertThat(item.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(item.required("onSale").asBoolean()).isFalse();
    for (String price : List.of("pricePaise", "mrpPaise", "discountPercent", "onlyVersion")) {
      assertThat(item.required(price).isNull()).as(price).isTrue();
    }
    assertThat(item.required("severalPrices").asBoolean()).isFalse();
    assertThat(shopper.browser().post(ITEMS, Map.of("product", a56)).code())
        .as("it cannot be added again, and it stays")
        .isEqualTo("product_not_on_sale");
    assertThat(rows()).hasSize(1);
    assertThat(shopper.browser().delete(ITEMS + "/" + a56).status()).isEqualTo(200);
    assertThat(rows()).isEmpty();
  }

  @Test
  void onlyAProductOnSaleCanBeSaved() {
    String draft = store.productOf(store.draft("Galaxy A99"), database);
    Browser browser = shopper.browser();

    assertThat(browser.post(ITEMS, Map.of("product", draft)).code()).isEqualTo("product_not_on_sale");
    assertThat(browser.post(ITEMS, Map.of("product", UUID.randomUUID().toString())).code())
        .isEqualTo("product_not_on_sale");
    assertThat(browser.post(ITEMS, Map.of("product", black)).code()).as("a version is no product").isEqualTo("product_not_on_sale");
    assertThat(browser.post(ITEMS, Map.of()).code()).isEqualTo("validation_failed");
    assertThat(browser.call("POST", ITEMS, "{\"product\":\"phone\"}").code()).isEqualTo("malformed_body");
    assertThat(browser.delete(ITEMS + "/phone").status()).isEqualTo(400);
    assertThat(rows()).isEmpty();
    assertThat(count("cart.wishlists")).as("a refused add makes no wishlist").isZero();
  }

  @Test
  void nobodyButAFullySignedInPersonHasAWishlist() {
    Browser stranger = new Browser(port);
    Browser admin = people.adminWithoutCode(port).browser();
    shopper.browser().post(ITEMS, Map.of("product", a56));

    for (Browser outside : List.of(stranger, admin)) {
      String refusal = outside == stranger ? "unauthenticated" : "totp_required";
      assertThat(outside.get(WISHLIST).code()).isEqualTo(refusal);
      assertThat(outside.post(ITEMS, Map.of("product", a56)).code()).isEqualTo(refusal);
      assertThat(outside.delete(ITEMS + "/" + a56).code()).isEqualTo(refusal);
    }
    Answer withCode = people.admin(port).browser().post(ITEMS, Map.of("product", a56));
    assertThat(withCode.status()).as("an admin with the code is a shopper too").isEqualTo(200);
    assertThat(rows()).hasSize(2).contains(shopper.id() + " " + a56);
  }

  @Test
  void anotherWebsiteCannotChangeIt() {
    shopper.browser().post(ITEMS, Map.of("product", a56));
    Browser forged = people.anotherDevice(shopper, port).withoutCsrfCookie();

    assertThat(forged.delete(ITEMS + "/" + a56).code()).isEqualTo("csrf_invalid");
    assertThat(forged.post(ITEMS, Map.of("product", store.productOf(store.cover("Clear Case"), database))).code())
        .isEqualTo("csrf_invalid");
    assertThat(rows()).containsExactly(shopper.id() + " " + a56);
  }

  @Test
  void oneShopperNeverSeesOrChangesAnothersWishlist() {
    Person other = people.shopper(port);
    shopper.browser().post(ITEMS, Map.of("product", a56));

    assertThat(other.browser().get(WISHLIST).body()).isEqualTo("{\"items\":[]}");
    assertThat(other.browser().delete(ITEMS + "/" + a56).body()).isEqualTo("{\"items\":[]}");
    assertThat(rows()).containsExactly(shopper.id() + " " + a56);
    // The id of the shopper in the address or the body names nothing.
    assertThat(other.browser().get(WISHLIST + "?user=" + shopper.id()).body()).isEqualTo("{\"items\":[]}");
    assertThat(other.browser().post(ITEMS, Map.of("product", a56, "user", shopper.id().toString())).status())
        .isEqualTo(200);
    assertThat(rows()).containsExactlyInAnyOrder(shopper.id() + " " + a56, other.id() + " " + a56);
    assertThat(other.browser().delete(ITEMS + "/" + a56).status()).isEqualTo(200);
    assertThat(rows()).containsExactly(shopper.id() + " " + a56);
  }

  @Test
  void aWishlistHoldsAHundredProducts() {
    fill(shopper.id(), 99);
    String cover = store.productOf(store.cover("Clear Case"), database);
    String another = store.productOf(store.cover("Leather Case"), database);
    Browser browser = shopper.browser();

    assertThat(browser.post(ITEMS, Map.of("product", cover)).status()).as("the 100th").isEqualTo(200);
    assertThat(browser.post(ITEMS, Map.of("product", another)).code()).isEqualTo("wishlist_full");
    assertThat(browser.post(ITEMS, Map.of("product", cover)).status())
        .as("one that is in already is no new wish")
        .isEqualTo(200);
    assertThat(count("cart.wishlist_items")).isEqualTo(100);
    assertThat(browser.delete(ITEMS + "/" + cover).status()).isEqualTo(200);
    assertThat(browser.post(ITEMS, Map.of("product", another)).status()).isEqualTo(200);
    assertThat(count("cart.wishlist_items")).isEqualTo(100);
    assertThat(people.shopper(port).browser().post(ITEMS, Map.of("product", cover)).status())
        .as("the limit is for one account")
        .isEqualTo(200);
  }

  @Test
  void tenAddsAtOnceNeverMakeMoreThanAHundred() throws Exception {
    store.cover("Clear Case");
    // Copies of a product with one version.
    Shelf.copy(database, "Clear Case", 10);
    List<String> products =
        database.queryForList(
            "SELECT cast(id AS text) FROM catalog.products WHERE name LIKE 'Clear Case %'", String.class);
    assertThat(products).hasSize(10);
    for (int round = 0; round < 5; round++) {
      database.update("DELETE FROM cart.wishlists");
      fill(shopper.id(), 99);

      // Each a browser of its own, with the shopper's cookies, as ten tabs.
      List<Answer> answers =
          atOnce(
              products.stream().map(product -> new Browser(port).withCookiesOf(shopper.browser())).toList(),
              products);

      assertThat(answers).extracting(Answer::status).as("round " + round).containsOnly(200, 409);
      assertThat(answers).filteredOn(answer -> answer.status() == 200).as("round " + round).hasSize(1);
      assertThat(answers)
          .filteredOn(answer -> answer.status() != 200)
          .extracting(Answer::code)
          .containsOnly("wishlist_full");
      assertThat(count("cart.wishlist_items")).as("round " + round).isEqualTo(100);
    }
  }

  @Test
  void aReadOfAHundredWishesAsksAsOftenAsOne() {
    shopper.browser().post(ITEMS, Map.of("product", a56));
    long one = statements.causedBy(() -> read(shopper.browser()), "cart", "catalog", "media");
    store.cover("Clear Case");
    Shelf.copy(database, "Clear Case", 98);
    for (String product :
        database.queryForList(
            "SELECT cast(id AS text) FROM catalog.products WHERE name LIKE 'Clear Case%'", String.class)) {
      assertThat(shopper.browser().post(ITEMS, Map.of("product", product)).status()).isEqualTo(200);
    }

    long hundred = statements.causedBy(() -> assertThat(read(shopper.browser()).required("items")).hasSize(100), "cart", "catalog", "media");

    assertThat(hundred).isEqualTo(one);
  }

  @Test
  void theTablesKeepTheirRules() {
    UUID user = shopper.id();
    UUID product = UUID.fromString(a56);
    database.update("INSERT INTO cart.wishlists (user_id, created_at) VALUES (?, now())", user);
    database.update(
        "INSERT INTO cart.wishlist_items (user_id, product_id, added_at) VALUES (?, ?, now())", user, product);

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO cart.wishlist_items (user_id, product_id, added_at) VALUES (?, ?, now())",
                    user,
                    product))
        .hasMessageContaining("wishlist_items_pk");
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO cart.wishlist_items (user_id, product_id, added_at) VALUES (?, ?, now())",
                    UUID.randomUUID(),
                    product))
        .hasMessageContaining("wishlist_items_wishlist_fk");
    assertThatThrownBy(() -> database.update("UPDATE cart.wishlist_items SET added_at = now()"))
        .as("the shop may not change a wish")
        .hasMessageContaining("permission denied");
    database.update("DELETE FROM cart.wishlists WHERE user_id = ?", user);
    assertThat(rows()).as("its wishes go with it").isEmpty();
  }

  // Helpers.

  private static JsonNode read(Browser browser) {
    Answer answer = browser.get(WISHLIST);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<JsonNode> itemsOf(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    var items = new ArrayList<JsonNode>();
    JSON.readTree(answer.body()).required("items").forEach(items::add);
    return items;
  }

  /** Every wish as "account product". */
  private List<String> rows() {
    return database.queryForList(
        "SELECT user_id || ' ' || product_id FROM cart.wishlist_items ORDER BY added_at", String.class);
  }

  private Instant addedAt(String product) {
    return database
        .queryForObject(
            "SELECT added_at FROM cart.wishlist_items WHERE product_id = ?::uuid", Timestamp.class, product)
        .toInstant();
  }

  private int count(String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  /** Wishes for products that nobody sells, older than anything a test adds, so they stand last. */
  private void fill(UUID user, int wishes) {
    database.update(
        "INSERT INTO cart.wishlists (user_id, created_at) VALUES (?, now()) ON CONFLICT DO NOTHING", user);
    database.update(
        """
        INSERT INTO cart.wishlist_items (user_id, product_id, added_at)
        SELECT ?, gen_random_uuid(), now() - interval '1 day' - number * interval '1 second'
          FROM generate_series(1, ?) AS number
        """,
        user,
        wishes);
  }

  /** Each browser adds its product at the same moment. */
  private static List<Answer> atOnce(List<Browser> browsers, List<String> products) throws Exception {
    var start = new CountDownLatch(1);
    var answers = new ArrayList<Answer>();
    try (var all = Executors.newFixedThreadPool(products.size())) {
      var running = new ArrayList<Future<Answer>>();
      for (int place = 0; place < products.size(); place++) {
        Browser browser = browsers.get(place);
        String product = products.get(place);
        running.add(
            all.submit(
                () -> {
                  start.await();
                  return browser.post(ITEMS, Map.of("product", product));
                }));
      }
      start.countDown();
      for (Future<Answer> answer : running) {
        answers.add(answer.get());
      }
    }
    return answers;
  }
}
