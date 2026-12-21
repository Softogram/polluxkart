package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What each line of a cart says about its price and its stock (#127), through the whole program and a real database.
 * A line remembers the price that the page showed when the shopper chose it, and says when today's is another; and it
 * says whether it can be ordered as it is, without ever saying how many units there are.
 */
@IntegrationTest
class CartNoticesTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";
  private static final long BLACK = 29_999_00;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Store store;
  private Browser guest;
  private String black;
  private String blue;
  private String phone;

  @BeforeEach
  void aPhoneInStock() {
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    phone = store.productOf(black, database);
    store.receive(black, 20);
    store.receive(blue, 20);
    guest = new Browser(port);
  }

  // The price seen

  @Test
  void aHigherPriceShowsBothPrices() {
    added(guest, black, 3, BLACK);

    priceOfBlack(31_999_00);

    JsonNode line = only(read(guest));
    assertThat(line.required("priceChange").asString()).isEqualTo("UP");
    assertThat(line.required("priceSeenPaise").asLong()).isEqualTo(BLACK);
    assertThat(line.required("pricePaise").asLong()).isEqualTo(31_999_00);
    assertThat(line.required("amountPaise").asLong())
        .as("the amount is always today's price")
        .isEqualTo(3 * 31_999_00L);
  }

  @Test
  void aLowerPriceIsToldToo() {
    added(guest, black, 1, BLACK);

    priceOfBlack(27_999_00);

    JsonNode line = only(read(guest));
    assertThat(line.required("priceChange").asString()).isEqualTo("DOWN");
    assertThat(line.required("priceSeenPaise").asLong()).isEqualTo(BLACK);
    assertThat(line.required("pricePaise").asLong()).isEqualTo(27_999_00);
  }

  @Test
  void aPriceThatIsTheSameAgainSaysNothing() {
    added(guest, black, 1, BLACK);
    assertThat(noticeOf(only(read(guest)))).as("before any change").isEqualTo("none");

    priceOfBlack(31_999_00);
    priceOfBlack(BLACK);

    assertThat(noticeOf(only(read(guest)))).isEqualTo("none");
  }

  @Test
  void anAddWithoutAShownPriceTakesTodays() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));

    assertThat(priceSeenOf(black)).isEqualTo(BLACK);
    priceOfBlack(31_999_00);
    assertThat(noticeOf(only(read(guest)))).isEqualTo("UP from 2999900");
  }

  /** A tab that stayed open since yesterday, when the price was lower. */
  @Test
  void anAddFromAnOldPageShowsTheRiseAtOnce() {
    Answer answer = guest.post(ITEMS, Map.of("sku", black, "quantity", 1, "priceSeenPaise", 27_999_00));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(noticeOf(only(JSON.readTree(answer.body())))).isEqualTo("UP from 2799900");
    assertThat(priceSeenOf(black)).isEqualTo(27_999_00);
  }

  /** The count in the header reads the cart on every page (#128), where nobody may see a notice. */
  @Test
  void readingNeverEndsANotice() {
    added(guest, black, 1, BLACK);
    priceOfBlack(31_999_00);

    for (int read = 0; read < 3; read++) {
      assertThat(noticeOf(only(read(guest)))).as("read " + read).isEqualTo("UP from 2999900");
    }
    assertThat(priceSeenOf(black)).isEqualTo(BLACK);
  }

  @Test
  void aChangeOfTheQuantityDoesNotEndIt() {
    added(guest, black, 1, BLACK);
    priceOfBlack(31_999_00);

    Answer more = guest.patch(ITEMS + "/" + black, Map.of("quantity", 2));

    assertThat(more.status()).as(more.body()).isEqualTo(200);
    JsonNode line = only(JSON.readTree(more.body()));
    assertThat(line.required("quantity").asInt()).isEqualTo(2);
    assertThat(noticeOf(line)).isEqualTo("UP from 2999900");
  }

  @Test
  void okKeepsTheLineAtThePriceThatThePageShowed() {
    added(guest, black, 2, BLACK);
    added(guest, blue, 1, 31_999_00);
    priceOfBlack(31_999_00);

    Answer ok = guest.put(seen(black), Map.of("priceSeenPaise", 31_999_00));

    assertThat(ok.status()).as(ok.body()).isEqualTo(200);
    JsonNode cart = JSON.readTree(ok.body());
    JsonNode line = lineOf(cart, black);
    assertThat(noticeOf(line)).isEqualTo("none");
    assertThat(line.required("quantity").asInt()).as("the quantity stays").isEqualTo(2);
    assertThat(cart.required("lines").get(0).required("sku").asString())
        .as("and so does its place")
        .isEqualTo(blue);
    assertThat(priceSeenOf(black)).isEqualTo(31_999_00);
    assertThat(priceSeenOf(blue)).as("its neighbour keeps its own").isEqualTo(31_999_00);
    assertThat(guest.cookiesOfLastAnswer())
        .as("a change of the cart keeps it 30 days more")
        .anyMatch(cookie -> cookie.startsWith(COOKIE + "=") && cookie.contains("; Max-Age=2592000"));

    Answer again = guest.put(seen(black), Map.of("priceSeenPaise", 31_999_00));
    assertThat(again.status()).isEqualTo(200);
    assertThat(again.body()).as("pressed twice").isEqualTo(ok.body());
  }

  /** The page showed 31,999, and by the press the price was 33,999 already. */
  @Test
  void okFromAnOldPageShowsTheNextRise() {
    added(guest, black, 1, BLACK);
    priceOfBlack(33_999_00);

    Answer ok = guest.put(seen(black), Map.of("priceSeenPaise", 31_999_00));

    assertThat(noticeOf(only(JSON.readTree(ok.body())))).isEqualTo("UP from 3199900");
  }

  @Test
  void addingMoreFromAPageWithTheNewPriceEndsTheNotice() {
    added(guest, black, 1, BLACK);
    priceOfBlack(31_999_00);

    Answer withoutAPrice = guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    assertThat(noticeOf(only(JSON.readTree(withoutAPrice.body()))))
        .as("without the price that the page showed, the line keeps its own")
        .isEqualTo("UP from 2999900");

    Answer withThePrice =
        guest.post(ITEMS, Map.of("sku", black, "quantity", 1, "priceSeenPaise", 31_999_00));
    JsonNode line = only(JSON.readTree(withThePrice.body()));
    assertThat(noticeOf(line)).isEqualTo("none");
    assertThat(line.required("quantity").asInt()).isEqualTo(3);
  }

  /** A tab from yesterday showed 30,999, and today the price is 31,999. */
  @Test
  void addingMoreFromAnOldPageKeepsWhatThatPageShowed() {
    added(guest, black, 1, BLACK);
    priceOfBlack(31_999_00);

    Answer more =
        guest.post(ITEMS, Map.of("sku", black, "quantity", 1, "priceSeenPaise", 30_999_00));

    assertThat(noticeOf(only(JSON.readTree(more.body())))).isEqualTo("UP from 3099900");
    assertThat(priceSeenOf(black)).isEqualTo(30_999_00);
  }

  @Test
  void okOnlyForALineOfThisCart() {
    Answer noCart = guest.put(seen(black), Map.of("priceSeenPaise", BLACK));
    assertThat(noCart.status()).as(noCart.body()).isEqualTo(404);
    assertThat(noCart.code()).isEqualTo("not_in_cart");
    assertThat(guest.cookie(COOKIE)).as("it makes no cart").isNull();

    added(guest, blue, 1, 31_999_00);
    var other = new Browser(port);
    added(other, black, 1, BLACK);
    Answer notHere = guest.put(seen(black), Map.of("priceSeenPaise", 1_00));
    assertThat(notHere.status()).isEqualTo(404);
    assertThat(notHere.code()).isEqualTo("not_in_cart");
    assertThat(priceSeenOf(black)).as("the other browser's line").isEqualTo(BLACK);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "{\"priceSeenPaise\":0}; validation_failed",
        "{\"priceSeenPaise\":-1}; validation_failed",
        "{\"priceSeenPaise\":1000000001}; validation_failed",
        "{}; validation_failed",
        "{\"priceSeenPaise\":null}; validation_failed",
        "{\"priceSeenPaise\":31999.5}; malformed_body",
        "{\"priceSeenPaise\":\"3199900\"}; malformed_body"
      })
  void anOkThatMakesNoSenseIsRefused(String body, String code) {
    added(guest, black, 1, BLACK);

    Answer answer = guest.call("PUT", seen(black), body);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    assertThat(priceSeenOf(black)).isEqualTo(BLACK);
  }

  @Test
  void theLimitsOfAPriceAreThoseOfCatalog() {
    added(guest, black, 1, BLACK);

    assertThat(guest.put(seen(black), Map.of("priceSeenPaise", 1)).status()).isEqualTo(200);
    assertThat(priceSeenOf(black)).isEqualTo(1);
    assertThat(guest.put(seen(black), Map.of("priceSeenPaise", 1_000_000_000)).status()).isEqualTo(200);
    assertThat(priceSeenOf(black)).isEqualTo(1_000_000_000);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "0; validation_failed",
        "1000000001; validation_failed",
        "29999.5; malformed_body",
        "\"2999900\"; malformed_body"
      })
  void anAddWithAShownPriceThatMakesNoSenseIsRefused(String price, String code) {
    Answer answer =
        guest.call(
            "POST", ITEMS, "{\"sku\":\"%s\",\"quantity\":1,\"priceSeenPaise\":%s}".formatted(black, price));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo(code);
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void aLineThatIsNotSoldAnyMoreSaysNothingOfPriceOrStock() {
    added(guest, black, 1, 27_999_00);
    store.archive(phone);

    JsonNode line = only(read(guest));

    assertThat(line.required("onSale").asBoolean()).isFalse();
    assertThat(line.required("priceChange").isNull()).isTrue();
    assertThat(line.required("priceSeenPaise").isNull()).isTrue();
    assertThat(line.required("stock").isNull()).isTrue();
  }

  /** A line from before #127, whose shopper the cart cannot know. */
  @Test
  void aLineWithoutAPriceSeenSaysNothingOfItsPrice() {
    added(guest, black, 1, BLACK);
    database.update("UPDATE cart.cart_items SET price_seen_paise = NULL");
    priceOfBlack(31_999_00);

    assertThat(noticeOf(only(read(guest)))).isEqualTo("none");

    added(guest, black, 1, 31_999_00);
    assertThat(priceSeenOf(black)).as("adding more gives it one").isEqualTo(31_999_00);
  }

  @Test
  void theSignedInCartTellsTheSameOnEveryDevice() {
    Person shopper = people.shopper(port);
    added(shopper.browser(), black, 1, BLACK);
    priceOfBlack(31_999_00);
    Browser phoneOfTheShopper = people.anotherDevice(shopper, port);
    assertThat(noticeOf(only(read(phoneOfTheShopper)))).isEqualTo("UP from 2999900");

    Answer ok = phoneOfTheShopper.put(seen(black), Map.of("priceSeenPaise", 31_999_00));

    assertThat(ok.status()).as(ok.body()).isEqualTo(200);
    assertThat(noticeOf(only(read(shopper.browser())))).isEqualTo("none");
  }

  /** "OK" is a change of the cart, as plus and minus are: the note of the last merge goes (#126). */
  @Test
  void okIsAChangeOfTheCart() {
    Person shopper = people.shopper(port);
    added(shopper.browser(), black, 1, BLACK);
    priceOfBlack(31_999_00);
    database.update("UPDATE cart.carts SET left_out = 3");
    assertThat(read(shopper.browser()).required("leftOut").asInt()).isEqualTo(3);

    Answer ok = shopper.browser().put(seen(black), Map.of("priceSeenPaise", 31_999_00));

    assertThat(JSON.readTree(ok.body()).required("leftOut").asInt()).isZero();
    assertThat(read(shopper.browser()).required("leftOut").asInt()).isZero();
  }

  // The merge (#126)

  @Test
  void aVersionInBothCartsKeepsTheLowerPriceSeen() {
    Person shopper = people.shopper(port);
    // Black: the guest chose it lower. Blue: the account did.
    added(shopper.browser(), black, 1, 31_999_00);
    added(guest, black, 1, 28_999_00);
    added(shopper.browser(), blue, 1, 30_999_00);
    added(guest, blue, 1, 32_999_00);
    priceOfBlack(BLACK);

    JsonNode cart = read(guest.with(shopper.browser().session()));

    assertThat(noticeOf(lineOf(cart, black))).isEqualTo("UP from 2899900");
    assertThat(noticeOf(lineOf(cart, blue))).isEqualTo("UP from 3099900");
  }

  @Test
  void aVersionOnlyTheGuestHeldKeepsItsPriceSeen() {
    Person shopper = people.shopper(port);
    added(shopper.browser(), blue, 1, 31_999_00);
    added(guest, black, 1, 27_999_00);

    JsonNode cart = read(guest.with(shopper.browser().session()));

    assertThat(noticeOf(lineOf(cart, black))).isEqualTo("UP from 2799900");
    assertThat(noticeOf(lineOf(cart, blue))).isEqualTo("none");
  }

  @Test
  void aMissingPriceSeenOnOneSideTakesTheOther() {
    Person shopper = people.shopper(port);
    added(shopper.browser(), black, 1, 27_999_00);
    added(shopper.browser(), blue, 1, 31_999_00);
    database.update(
        "UPDATE cart.cart_items SET price_seen_paise = NULL WHERE sku_id = ?::uuid", blue);
    added(guest, black, 1, BLACK);
    added(guest, blue, 1, 30_999_00);
    database.update(
        "UPDATE cart.cart_items SET price_seen_paise = NULL WHERE sku_id = ?::uuid AND cart_id ="
            + " (SELECT id FROM cart.carts WHERE token_hash IS NOT NULL)",
        black);

    JsonNode cart = read(guest.with(shopper.browser().session()));

    assertThat(noticeOf(lineOf(cart, black))).as("the account's").isEqualTo("UP from 2799900");
    assertThat(noticeOf(lineOf(cart, blue))).as("the guest's").isEqualTo("UP from 3099900");
  }

  // Stock

  @Test
  void eachLineSaysWhetherItCanBeOrderedAsItIs() {
    String cover = store.cover("Clear Case");
    store.receive(cover, 1);
    added(guest, black, 2, BLACK);
    added(guest, blue, 3, 31_999_00);
    added(guest, cover, 1, null);
    store.lose(black, 18);
    store.lose(blue, 18);
    store.lose(cover, 1);

    JsonNode cart = read(guest);

    assertThat(lineOf(cart, black).required("stock").asString()).as("2 of 2").isEqualTo("IN_STOCK");
    assertThat(lineOf(cart, blue).required("stock").asString()).as("3 of 2").isEqualTo("SHORT_OF_STOCK");
    assertThat(lineOf(cart, cover).required("stock").asString()).as("1 of 0").isEqualTo("OUT_OF_STOCK");
    assertThat(cart.required("units").asInt()).as("every line on sale counts").isEqualTo(6);
    assertThat(cart.required("subtotalPaise").asLong())
        .as("the subtotal follows the prices, not the stock")
        .isEqualTo(2 * BLACK + 3 * 31_999_00L + 29_999_00L);
    assertThat(quantityOf(blue)).as("nothing is lowered by itself").isEqualTo(3);
  }

  @Test
  void choosingFewerEndsShortOfStock() {
    added(guest, blue, 3, 31_999_00);
    store.lose(blue, 18);
    assertThat(only(read(guest)).required("stock").asString()).isEqualTo("SHORT_OF_STOCK");

    Answer fewer = guest.patch(ITEMS + "/" + blue, Map.of("quantity", 2));

    assertThat(only(JSON.readTree(fewer.body())).required("stock").asString()).isEqualTo("IN_STOCK");
  }

  @Test
  void unitsHeldForAnOrderCannotBeOrderedAgain() {
    added(guest, black, 1, BLACK);
    Store.hold(database, black, 20);

    assertThat(only(read(guest)).required("stock").asString()).isEqualTo("OUT_OF_STOCK");
  }

  /** Every field of a line is one that a shopper may read: none says how many units there are. */
  @Test
  void theAnswerNeverSaysHowManyUnitsThereAre() {
    added(guest, blue, 7, 31_999_00);
    store.lose(blue, 15);

    JsonNode line = only(read(guest));

    assertThat(line.propertyNames())
        .containsExactlyInAnyOrder(
            "sku", "slug", "name", "brand", "choices", "options", "picture", "quantity", "onSale",
            "pricePaise", "mrpPaise", "discountPercent", "amountPaise", "mergedQuantity",
            "priceChange", "priceSeenPaise", "stock");
    assertThat(line.required("stock").asString()).isEqualTo("SHORT_OF_STOCK");
  }

  @Test
  void aCartOfThirtyLinesAsksInventoryAsOftenAsOneOfOne() {
    added(guest, black, 1, BLACK);
    long one = statements.causedBy(() -> guest.get(CART), "inventory");
    store.cover("Clear Case");
    com.polluxkart.catalog.Shelf.copy(database, "Clear Case", 29);
    database.update(
        """
        INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at)
        SELECT (SELECT id FROM cart.carts), sku.id, 1, now()
          FROM catalog.skus sku JOIN catalog.products product ON product.id = sku.product_id
         WHERE product.name LIKE 'Clear Case %'
        """);
    assertThat(read(guest).required("lines")).hasSize(30);

    long thirty = statements.causedBy(() -> guest.get(CART), "inventory");

    assertThat(one).isEqualTo(1);
    assertThat(thirty).isEqualTo(one);
  }

  @Test
  void aCartWithNothingOnSaleAsksInventoryNothing() {
    added(guest, black, 1, BLACK);
    store.archive(phone);

    assertThat(statements.causedBy(() -> guest.get(CART), "inventory")).isZero();
    assertThat(statements.causedBy(() -> new Browser(port).get(CART), "inventory", "catalog"))
        .as("an empty cart asks nobody")
        .isZero();
  }

  // Helpers

  private void priceOfBlack(long pricePaise) {
    store.reprice(phone, black, "GALAXY-A56-BK", pricePaise, "Black");
  }

  private static String seen(String sku) {
    return ITEMS + "/" + sku + "/price-seen";
  }

  private static void added(Browser browser, String sku, int quantity, @Nullable Long priceSeenPaise) {
    var body = new java.util.HashMap<String, Object>(Map.of("sku", sku, "quantity", quantity));
    if (priceSeenPaise != null) {
      body.put("priceSeenPaise", priceSeenPaise);
    }
    Answer answer = browser.post(ITEMS, body);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  private static void added(Browser browser, String sku, int quantity, long priceSeenPaise) {
    added(browser, sku, quantity, Long.valueOf(priceSeenPaise));
  }

  /** "none", or "UP from 2999900": what the line says of its price, and from which price. */
  private static String noticeOf(JsonNode line) {
    JsonNode change = line.required("priceChange");
    JsonNode seen = line.required("priceSeenPaise");
    if (change.isNull()) {
      assertThat(seen.isNull()).as("a price seen only beside a change").isTrue();
      return "none";
    }
    return change.asString() + " from " + seen.asLong();
  }

  private JsonNode read(Browser browser) {
    Answer answer = browser.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static JsonNode only(JsonNode cart) {
    assertThat(cart.required("lines")).hasSize(1);
    return cart.required("lines").get(0);
  }

  private static JsonNode lineOf(JsonNode cart, String sku) {
    var found = new ArrayList<JsonNode>();
    cart.required("lines").forEach(line -> {
      if (line.required("sku").asString().equals(sku)) {
        found.add(line);
      }
    });
    assertThat(found).as("the line of " + sku).hasSize(1);
    return found.getFirst();
  }

  private long priceSeenOf(String sku) {
    return database.queryForObject(
        "SELECT price_seen_paise FROM cart.cart_items WHERE sku_id = ?::uuid", Long.class, sku);
  }

  private int quantityOf(String sku) {
    return database.queryForObject(
        "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  private int count(String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }
}
