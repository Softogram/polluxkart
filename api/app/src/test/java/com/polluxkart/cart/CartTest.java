package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.Statements;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cart of a guest, through the whole program and a real database, as a browser uses it: every request goes
 * through every filter, with the cookie that the last answer set.
 */
@IntegrationTest
class CartTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Store store;
  private Browser guest;
  private String black;
  private String blue;

  @BeforeEach
  void aPhoneInStock() {
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    store.receive(black, 20);
    store.receive(blue, 20);
    guest = new Browser(port);
  }

  @Test
  void theFirstAddMakesTheCartWithEverySumWorkedOut() {
    Answer answer = guest.post(ITEMS, Map.of("sku", black, "quantity", 2));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode cart = JSON.readTree(answer.body());
    assertThat(cart.required("lines")).hasSize(1);
    JsonNode line = cart.required("lines").get(0);
    assertThat(line.required("sku").asString()).isEqualTo(black);
    assertThat(line.required("slug").asString()).isEqualTo("samsung-galaxy-a56");
    assertThat(line.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(line.required("brand").asString()).isEqualTo("Samsung");
    assertThat(line.required("choices").asString()).isEqualTo("Black");
    assertThat(line.required("options").toString()).isEqualTo("{\"colour\":\"Black\"}");
    assertThat(line.required("quantity").asInt()).isEqualTo(2);
    assertThat(line.required("onSale").asBoolean()).isTrue();
    assertThat(line.required("pricePaise").asLong()).isEqualTo(29_999_00);
    assertThat(line.required("mrpPaise").asLong()).isEqualTo(34_999_00);
    assertThat(line.required("discountPercent").asInt()).isEqualTo(14);
    assertThat(line.required("amountPaise").asLong()).isEqualTo(59_998_00);
    assertThat(line.required("picture").required("alt").asString()).isEqualTo("Galaxy A56, the box");
    assertThat(line.required("picture").required("files")).isNotEmpty();
    assertThat(cart.required("units").asInt()).isEqualTo(2);
    assertThat(cart.required("subtotalPaise").asLong()).isEqualTo(59_998_00);
    assertThat(count("cart.carts")).isEqualTo(1);
    assertThat(count("cart.cart_items")).isEqualTo(1);
  }

  /** Whoever has the token has the cart, so no script may read it, and the database keeps only its hash. */
  @Test
  void theCookieIsSafeAndTheDatabaseKeepsOnlyItsHash() throws Exception {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));

    String cookie = setCookie(guest);
    assertThat(cookie)
        .startsWith(COOKIE + "=")
        .contains("; Path=/", "; Max-Age=2592000", "; Secure", "; HttpOnly", "; SameSite=Lax")
        .doesNotContain("Domain");
    String token = guest.cookie(COOKIE);
    assertThat(token).matches("[A-Za-z0-9_-]{43}");
    byte[] kept =
        database.queryForObject("SELECT token_hash FROM cart.carts", byte[].class);
    assertThat(kept)
        .isEqualTo(
            MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    assertThat(
            database.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_schema = 'cart'",
                String.class))
        .as("no column for the token itself")
        .doesNotContain("token");
  }

  @Test
  void addingAgainRaisesTheQuantityAndKeepsTheCartLonger() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 2));
    String token = guest.cookie(COOKIE);

    Answer again = guest.post(ITEMS, Map.of("sku", black, "quantity", 3));

    assertThat(again.status()).as(again.body()).isEqualTo(200);
    JsonNode cart = JSON.readTree(again.body());
    assertThat(cart.required("lines")).hasSize(1);
    assertThat(cart.required("lines").get(0).required("quantity").asInt()).isEqualTo(5);
    assertThat(setCookie(guest)).contains("; Max-Age=2592000");
    assertThat(guest.cookie(COOKIE)).as("the same cart").isEqualTo(token);
    assertThat(count("cart.carts")).isEqualTo(1);
  }

  /** Each change of one cart waits for the one before it, so no press is lost. */
  @Test
  void twoAddsAtTheSameMomentAddUp() throws Exception {
    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));
    for (int round = 0; round < 5; round++) {
      database.update("DELETE FROM cart.cart_items WHERE sku_id = ?::uuid", black);

      List<Answer> answers =
          Browser.atOnce(
              () -> guest.post(ITEMS, Map.of("sku", black, "quantity", 1)),
              () -> guest.post(ITEMS, Map.of("sku", black, "quantity", 1)));

      assertThat(answers).extracting(Answer::status).containsOnly(200);
      assertThat(quantityOf(black)).as("round " + round).isEqualTo(2);
    }
  }

  @Test
  void aLineHoldsAtMostTen() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 8));

    Answer more = guest.post(ITEMS, Map.of("sku", black, "quantity", 3));

    assertThat(more.status()).as(more.body()).isEqualTo(409);
    assertThat(more.code()).isEqualTo("quantity_limit");
    assertThat(quantityOf(black)).isEqualTo(8);
    assertThat(guest.post(ITEMS, Map.of("sku", black, "quantity", 2)).status()).isEqualTo(200);
    assertThat(quantityOf(black)).isEqualTo(10);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"sku\":\"%s\",\"quantity\":0}",
        "{\"sku\":\"%s\",\"quantity\":11}",
        "{\"sku\":\"%s\",\"quantity\":-1}",
        "{\"sku\":\"%s\",\"quantity\":1.5}",
        "{\"sku\":\"%s\",\"quantity\":\"2\"}",
        "{\"sku\":\"%s\",\"quantity\":true}",
        "{\"sku\":\"%s\"}",
        "{\"quantity\":1}",
        "{\"sku\":\"black\",\"quantity\":1}",
        "{\"sku\":\"%s\",\"quantity\":10000000000}"
      })
  void aQuantityThatMakesNoSenseIsRefused(String body) {
    Answer answer = guest.call("POST", ITEMS, body.formatted(black));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isIn("validation_failed", "malformed_body");
    assertThat(guest.cookie(COOKIE)).isNull();
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void aWrongQuantityNamesTheField() {
    Answer answer = guest.post(ITEMS, Map.of("sku", black, "quantity", 0));

    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body()).contains("\"quantity\"");
  }

  /** Every version that nobody may buy now gets the same answer, so a stranger learns nothing about drafts. */
  @Test
  void onlyAVersionOnSaleGoesIn() {
    String ofADraft = store.draft("Galaxy A99");
    store.receive(ofADraft, 5);
    List<String> archived = store.phone("Galaxy A17");
    store.receive(archived.get(0), 5);
    store.archive(store.productOf(archived.get(0), database));
    List<String> off = store.phone("Galaxy A27");
    store.receive(off.get(0), 5);
    store.switchOff(store.productOf(off.get(0), database), off.get(0), "GALAXY-A27-BK", 29_999_00, "Black");

    var answers = new ArrayList<String>();
    for (String sku : List.of(ofADraft, archived.get(0), off.get(0), UUID.randomUUID().toString())) {
      Answer answer = guest.post(ITEMS, Map.of("sku", sku, "quantity", 1));
      assertThat(answer.status()).as(answer.body()).isEqualTo(409);
      assertThat(answer.code()).isEqualTo("not_on_sale");
      answers.add(answer.body().replaceAll("\"(instance|requestId|traceId)\":\"[^\"]*\"", ""));
    }

    assertThat(answers).as("the same answer for each").containsOnly(answers.getFirst());
    assertThat(guest.cookie(COOKIE)).isNull();
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void aVersionThatCannotBeBoughtNowStaysOut() {
    List<String> neverReceived = store.phone("Galaxy A17");
    Answer answer = guest.post(ITEMS, Map.of("sku", neverReceived.get(0), "quantity", 1));

    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("out_of_stock");
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void unitsHeldForOrdersCannotGoIntoACart() {
    List<String> held = store.phone("Galaxy A17");
    store.receive(held.get(0), 1);
    // As an order holds it, until orders exist (#133).
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?::uuid, 'RESERVE', 0, 1, gen_random_uuid())
        """,
        held.get(0));

    Answer answer = guest.post(ITEMS, Map.of("sku", held.get(0), "quantity", 1));

    assertThat(answer.code()).isEqualTo("out_of_stock");
  }

  @Test
  void aCartHoldsAtMostFiftyVersions() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    UUID cart = database.queryForObject("SELECT id FROM cart.carts", UUID.class);
    for (int line = 0; line < 48; line++) {
      database.update(
          "INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at) VALUES (?, ?, 1, now())",
          cart,
          UUID.randomUUID());
    }
    assertThat(guest.post(ITEMS, Map.of("sku", blue, "quantity", 1)).status()).as("the 50th").isEqualTo(200);
    List<String> another = store.phone("Galaxy A17");
    store.receive(another.get(0), 5);

    Answer full = guest.post(ITEMS, Map.of("sku", another.get(0), "quantity", 1));

    assertThat(full.status()).as(full.body()).isEqualTo(409);
    assertThat(full.code()).isEqualTo("cart_full");
    assertThat(count("cart.cart_items")).isEqualTo(50);
    assertThat(guest.post(ITEMS, Map.of("sku", blue, "quantity", 1)).status())
        .as("one more of a version that is there")
        .isEqualTo(200);
  }

  @Test
  void withoutACookieTheCartIsEmptyAndNothingIsWritten() {
    Answer answer = guest.get(CART);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"lines\":[],\"units\":0,\"subtotalPaise\":0,\"leftOut\":0}");
    assertThat(guest.cookiesOfLastAnswer()).noneMatch(cookie -> cookie.startsWith(COOKIE));
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void theNewestLineStandsFirst() {
    List<String> other = store.phone("Galaxy A17");
    store.receive(other.get(0), 5);
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    guest.post(ITEMS, Map.of("sku", other.get(0), "quantity", 1));
    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));
    // Again, which raises the quantity and leaves the order alone.
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));

    JsonNode lines = read(guest).required("lines");

    assertThat(lines.valueStream().map(line -> line.required("sku").asString()))
        .containsExactly(blue, other.get(0), black);
  }

  @Test
  void theShopperSetsHowMany() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));

    Answer seven = guest.patch(ITEMS + "/" + black, Map.of("quantity", 7));
    assertThat(seven.status()).as(seven.body()).isEqualTo(200);
    JsonNode cart = JSON.readTree(seven.body());
    assertThat(cart.required("units").asInt()).isEqualTo(8);
    assertThat(cart.required("subtotalPaise").asLong()).isEqualTo(7 * 29_999_00L + 31_999_00L);
    assertThat(setCookie(guest)).contains("; Max-Age=2592000");

    Answer ten = guest.patch(ITEMS + "/" + black, Map.of("quantity", 10));
    assertThat(JSON.readTree(ten.body()).required("lines").get(1).required("amountPaise").asLong())
        .isEqualTo(10 * 29_999_00L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"quantity\":0}", "{\"quantity\":11}", "{\"quantity\":1.5}", "{}"})
  void aChangeThatMakesNoSenseIsRefused(String body) {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 3));

    Answer answer = guest.call("PATCH", ITEMS + "/" + black, body);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(quantityOf(black)).isEqualTo(3);
  }

  @Test
  void onlyALineThatIsThereCanBeChanged() {
    Answer noCart = guest.patch(ITEMS + "/" + black, Map.of("quantity", 2));
    assertThat(noCart.status()).as(noCart.body()).isEqualTo(404);
    assertThat(noCart.code()).isEqualTo("not_in_cart");

    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));
    Answer notThere = guest.patch(ITEMS + "/" + black, Map.of("quantity", 2));
    assertThat(notThere.status()).isEqualTo(404);
    assertThat(notThere.code()).isEqualTo("not_in_cart");
  }

  @Test
  void removingTwiceDoesNoHarm() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));

    Answer once = guest.delete(ITEMS + "/" + black);
    Answer twice = guest.delete(ITEMS + "/" + black);

    assertThat(once.status()).as(once.body()).isEqualTo(200);
    assertThat(twice.status()).isEqualTo(200);
    assertThat(JSON.readTree(twice.body()).required("lines")).hasSize(1);
    assertThat(once.body()).isEqualTo(twice.body());
    assertThat(new Browser(port).delete(ITEMS + "/" + black).status()).as("without a cart").isEqualTo(200);
  }

  /** It stays until the shopper removes it, without a price, and no sum counts it. */
  @Test
  void aLineThatIsNotSoldAnyMoreHasNoPrice() {
    List<String> other = store.phone("Galaxy A17");
    store.receive(other.get(0), 5);
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    guest.post(ITEMS, Map.of("sku", other.get(0), "quantity", 2));

    store.archive(store.productOf(other.get(0), database));

    JsonNode cart = read(guest);
    JsonNode gone = cart.required("lines").get(0);
    assertThat(gone.required("name").asString()).isEqualTo("Galaxy A17");
    assertThat(gone.required("onSale").asBoolean()).isFalse();
    assertThat(gone.required("quantity").asInt()).isEqualTo(2);
    for (String price : List.of("pricePaise", "mrpPaise", "discountPercent", "amountPaise")) {
      assertThat(gone.required(price).isNull()).as(price).isTrue();
    }
    assertThat(cart.required("units").asInt()).isEqualTo(1);
    assertThat(cart.required("subtotalPaise").asLong()).isEqualTo(29_999_00);
    Answer removed = guest.delete(ITEMS + "/" + other.get(0));
    assertThat(JSON.readTree(removed.body()).required("lines")).hasSize(1);
  }

  @Test
  void theCartShowsTodaysPrice() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 2));

    store.reprice(store.productOf(black, database), black, "GALAXY-A56-BK", 27_999_00, "Black");

    JsonNode line = read(guest).required("lines").get(0);
    assertThat(line.required("pricePaise").asLong()).isEqualTo(27_999_00);
    assertThat(line.required("amountPaise").asLong()).isEqualTo(55_998_00);
  }

  /** The blue one has a picture of its own, and the black one has none, so it shows the first. */
  @Test
  void eachLineShowsAPictureOfItsVersion() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));

    JsonNode lines = read(guest).required("lines");

    assertThat(lines.get(0).required("picture").required("alt").asString()).isEqualTo("Galaxy A56 in blue");
    assertThat(lines.get(1).required("picture").required("alt").asString()).isEqualTo("Galaxy A56, the box");
  }

  @Test
  void aCartOfThirtyLinesIsReadWithAsManyQueriesAsOneOfOne() {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    var one = queriesOfARead();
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

    var thirty = queriesOfARead();

    assertThat(thirty).isEqualTo(one);
    assertThat(one).containsExactly(1L, 2L, 1L);
  }

  /** It is one shopper's, and it changes with every press, so no proxy and no browser may keep it. */
  @Test
  void theAnswerIsNeverKept() throws Exception {
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    var client = java.net.http.HttpClient.newHttpClient();
    var asked =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + CART))
            .header("Cookie", COOKIE + "=" + guest.cookie(COOKIE))
            .build();

    var answer = client.send(asked, java.net.http.HttpResponse.BodyHandlers.ofString());

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.body()).contains(black);
    assertThat(answer.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    assertThat(answer.headers().allValues("Set-Cookie")).as("a read sets nothing").isEmpty();
  }

  private List<Long> queriesOfARead() {
    return List.of(
        statements.causedBy(() -> guest.get(CART), "cart"),
        statements.causedBy(() -> guest.get(CART), "catalog"),
        statements.causedBy(() -> guest.get(CART), "media"));
  }

  private JsonNode read(Browser browser) {
    Answer answer = browser.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static String setCookie(Browser browser) {
    return browser.cookiesOfLastAnswer().stream()
        .filter(cookie -> cookie.startsWith(COOKIE + "="))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no cookie of the cart"));
  }

  private int quantityOf(String sku) {
    return database.queryForObject(
        "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  private int count(String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }
}
