package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cart of a shopper who is signed in: the account's, the same on every device, and nobody else's. Every request
 * goes through every filter, with the session cookie of the shopper.
 */
@IntegrationTest
class SignedInCartTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Store store;
  private String black;
  private String blue;
  private Person shopper;

  @BeforeEach
  void aPhoneInStockAndAShopper() {
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    store.receive(black, 20);
    store.receive(blue, 20);
    shopper = people.shopper(port);
  }

  @Test
  void theCartOfASignedInShopperBelongsToTheAccount() {
    Answer answer = shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 2));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode cart = JSON.readTree(answer.body());
    assertThat(cart.required("lines")).hasSize(1);
    assertThat(cart.required("lines").get(0).required("quantity").asInt()).isEqualTo(2);
    assertThat(cart.required("lines").get(0).required("mergedQuantity").isNull()).isTrue();
    assertThat(cart.required("units").asInt()).isEqualTo(2);
    assertThat(cart.required("leftOut").asInt()).isZero();
    assertThat(shopper.browser().cookiesOfLastAnswer()).noneMatch(cookie -> cookie.startsWith(COOKIE));
    assertThat(
            database.queryForList(
                "SELECT cast(user_id AS text) AS account, token_hash IS NULL AS tokenless FROM cart.carts"))
        .containsExactly(Map.of("account", shopper.id().toString(), "tokenless", true));
  }

  @Test
  void itIsTheSameCartOnEveryDevice() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 2));
    Browser phone = people.anotherDevice(shopper, port);

    assertThat(read(phone).required("lines").get(0).required("sku").asString()).isEqualTo(black);

    assertThat(phone.post(ITEMS, Map.of("sku", blue, "quantity", 1)).status()).isEqualTo(200);
    assertThat(phone.patch(ITEMS + "/" + black, Map.of("quantity", 4)).status()).isEqualTo(200);
    JsonNode onTheLaptop = read(shopper.browser());
    assertThat(onTheLaptop.required("lines")).hasSize(2);
    assertThat(onTheLaptop.required("units").asInt()).isEqualTo(5);
    assertThat(count("cart.carts")).isEqualTo(1);

    assertThat(phone.delete(ITEMS + "/" + black).status()).isEqualTo(200);
    assertThat(read(shopper.browser()).required("lines"))
        .singleElement()
        .satisfies(line -> assertThat(line.required("sku").asString()).isEqualTo(blue));
  }

  @Test
  void aLookWithoutACartWritesNothing() {
    Answer answer = shopper.browser().get(CART);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"lines\":[],\"units\":0,\"subtotalPaise\":0,\"leftOut\":0}");
    assertThat(shopper.browser().cookiesOfLastAnswer()).noneMatch(cookie -> cookie.startsWith(COOKIE));
    assertThat(shopper.browser().delete(ITEMS + "/" + black).status()).isEqualTo(200);
    assertThat(count("cart.carts")).isZero();
  }

  @Test
  void theRulesOfACartHoldForAnAccountToo() {
    Browser browser = shopper.browser();
    browser.post(ITEMS, Map.of("sku", black, "quantity", 8));

    assertThat(browser.post(ITEMS, Map.of("sku", black, "quantity", 3)).code()).isEqualTo("quantity_limit");
    assertThat(browser.post(ITEMS, Map.of("sku", store.draft("Galaxy A99"), "quantity", 1)).code())
        .isEqualTo("not_on_sale");
    assertThat(browser.post(ITEMS, Map.of("sku", store.phone("Galaxy A17").get(0), "quantity", 1)).code())
        .isEqualTo("out_of_stock");
    assertThat(browser.patch(ITEMS + "/" + blue, Map.of("quantity", 2)).code()).isEqualTo("not_in_cart");
    assertThat(browser.post(ITEMS, Map.of("sku", black, "quantity", 0)).code()).isEqualTo("validation_failed");

    UUID cart = database.queryForObject("SELECT id FROM cart.carts", UUID.class);
    for (int line = 0; line < 49; line++) {
      database.update(
          "INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at) VALUES (?, ?, 1, now())",
          cart,
          UUID.randomUUID());
    }
    assertThat(browser.post(ITEMS, Map.of("sku", blue, "quantity", 1)).code()).isEqualTo("cart_full");
    assertThat(quantityOf(black)).isEqualTo(8);
  }

  /** The limit is for new guest carts. An account has one cart, however often it is made. */
  @Test
  void aConnectionAtItsLimitOfNewCartsStillFillsTheCartOfAnAccount() {
    for (int cart = 0; cart < 100; cart++) {
      Answer answer = new Browser(port, "203.0.113.226").post(ITEMS, Map.of("sku", black, "quantity", 1));
      assertThat(answer.status()).as("cart " + cart + ": " + answer.body()).isEqualTo(200);
    }
    assertThat(new Browser(port, "203.0.113.226").post(ITEMS, Map.of("sku", black, "quantity", 1)).status())
        .isEqualTo(429);

    Answer signedIn =
        new Browser(port, "203.0.113.226")
            .with(shopper.browser().session())
            .post(ITEMS, Map.of("sku", black, "quantity", 1));

    assertThat(signedIn.status()).as(signedIn.body()).isEqualTo(200);
  }

  /** No address names a cart, so another shopper can only ever reach their own. */
  @Test
  void aShopperReachesOnlyTheirOwnCart() {
    shopper.browser().post(ITEMS, Map.of("sku", black, "quantity", 3));
    Browser other = people.shopper(port).browser();

    assertThat(other.patch(ITEMS + "/" + black, Map.of("quantity", 1)).code()).isEqualTo("not_in_cart");
    assertThat(other.delete(ITEMS + "/" + black).body()).contains("\"lines\":[]");
    assertThat(other.get(CART).body()).contains("\"lines\":[]");
    assertThat(other.withCookie(COOKIE, shopper.id().toString()).get(CART).body()).contains("\"lines\":[]");

    assertThat(quantityOf(black)).isEqualTo(3);
    assertThat(read(shopper.browser()).required("units").asInt()).isEqualTo(3);
  }

  private JsonNode read(Browser browser) {
    Answer answer = browser.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private int quantityOf(String sku) {
    return database.queryForObject(
        "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  private int count(String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }
}
