package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.JSON;
import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.stockOf;
import static com.polluxkart.order.Checkout.totalOf;
import static com.polluxkart.order.Checkout.withoutRequestId;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.ServiceCalls;
import com.polluxkart.Statements;
import com.polluxkart.cart.Store;
import com.polluxkart.catalog.Shelf;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * "Buy again" from a past order (#356): the lines of the shopper's own order that are still on sale go into their own
 * cart, at today's prices, and every other line is named. Every order is placed through checkout, as the page does,
 * because buying again reads what placing saved. The ids are those of the test plan,
 * docs/design/test/issue-356-buy-again.md.
 */
@IntegrationTest
class BuyAgainTest {

  /** Pincodes that no other test uses: 410000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(410_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());
  private static final String CART = "/api/v1/cart";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private Statements statements;
  @Autowired private ServiceCalls calls;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Store store;
  private String black;
  private String blue;
  private String cover;
  private Person shopper;
  private String home;

  @BeforeEach
  void aShopThatDeliversAndAShopperWithAnAddress() {
    Areas.asANewShopHasThem(database);
    store = new Store(people.admin(port).browser(), database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    cover = store.cover("Clear Case");
    for (String sku : List.of(black, blue, cover)) {
      store.receive(sku, 20);
    }
    String lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    shopper = people.shopper(port);
    home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
  }

  @AfterEach
  void asANewShopHasIt() {
    Areas.asANewShopHasThem(database);
  }

  /** A1: every line goes in at the order's quantity, in the order of the order, with the order's price as seen. */
  @Test
  void theLinesOfAnOrderGoBackIntoTheCart() {
    String number = theOrder();
    assertThat(cartOf(shopper)).as("placing took the lines out").isEmpty();

    Answer answer = buyAgain(shopper.browser(), number);

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode bought = JSON.readTree(answer.body());
    assertThat(bought.propertyNames()).containsExactly("lines", "inCart", "leftOut");
    assertThat(bought.required("inCart").asInt()).isEqualTo(3);
    assertThat(bought.required("leftOut").asInt()).isZero();
    List<String> skus = skusOf(number);
    assertThat(skus).as("the newest line of the cart first, as placing keeps it").containsExactly(cover, blue, black);
    Map<String, String> named = Map.of(black, "Galaxy A56|Black|2", blue, "Galaxy A56|Blue|1", cover, "Clear Case||3");
    for (int i = 0; i < skus.size(); i++) {
      JsonNode line = bought.required("lines").get(i);
      assertThat(line.propertyNames())
          .containsExactly("name", "brand", "choices", "quantity", "outcome", "fewerInStock");
      assertThat(line.required("name").asString() + "|" + line.required("choices").asString() + "|"
              + line.required("quantity").asInt())
          .isEqualTo(named.get(skus.get(i)));
      assertThat(line.required("brand").asString()).isEqualTo("Samsung");
    }
    assertThat(outcomes(bought, number)).containsOnly(Map.entry(black, "PUT_IN"), Map.entry(blue, "PUT_IN"), Map.entry(cover, "PUT_IN"));
    assertThat(cartOf(shopper))
        .as("each at its quantity and the order's price, the first line of the order at the top")
        .containsExactly(
            Map.entry(skus.get(0), quantityOf(skus.get(0)) + " seen at " + unitPriceOf(number, skus.get(0))),
            Map.entry(skus.get(1), quantityOf(skus.get(1)) + " seen at " + unitPriceOf(number, skus.get(1))),
            Map.entry(skus.get(2), quantityOf(skus.get(2)) + " seen at " + unitPriceOf(number, skus.get(2))));
    JsonNode cart = read(shopper.browser());
    assertThat(cart.required("lines").valueStream().map(line -> line.required("sku").asString()))
        .containsExactlyElementsOf(skus);
    assertThat(cart.required("lines").valueStream().map(line -> line.required("priceChange").isNull()))
        .containsOnly(true);
    assertThat(cart.required("units").asInt()).isEqualTo(6);
  }

  /** A2: a line goes in at today's price, and the cart says that it went up from the order's. */
  @Test
  void aLineGoesInAtTodaysPriceWithTheOrdersAsSeen() {
    String number = theOrder();
    store.reprice(store.productOf(black, database), black, "GALAXY-A56-BK", 32_999_00L, "Black");

    assertThat(buyAgain(shopper.browser(), number).status()).isEqualTo(200);

    JsonNode cart = read(shopper.browser());
    JsonNode line = lineOf(cart, black);
    assertThat(line.required("pricePaise").asLong()).isEqualTo(32_999_00L);
    assertThat(line.required("priceSeenPaise").asLong()).isEqualTo(29_999_00L);
    assertThat(line.required("priceChange").asString()).isEqualTo("UP");
    assertThat(line.required("amountPaise").asLong()).isEqualTo(2 * 32_999_00L);
    assertThat(cart.required("subtotalPaise").asLong()).isEqualTo(2 * 32_999_00L + 31_999_00L + 3 * 29_999_00L);
  }

  /** A3, A4: another shopper's number answers as a number that no order has, and no cart changes. */
  @Test
  void anotherShoppersOrderGoesIntoNobodysCart() {
    String number = theOrder();
    Person other = people.shopper(port);
    add(other.browser(), cover, 1);
    Map<String, String> before = cartOf(other);
    String changedBefore = changedAt(other);

    Answer theirs = buyAgain(other.browser(), number);
    Answer none = buyAgain(other.browser(), "PK0001-99999");

    for (Answer answer : List.of(theirs, none)) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(404);
      assertThat(answer.code()).isEqualTo("order_not_found");
    }
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(theirs.body()).doesNotContain(number, "Galaxy", "Clear Case");
    assertThat(cartOf(other)).isEqualTo(before);
    assertThat(changedAt(other)).isEqualTo(changedBefore);
    assertThat(cartOf(shopper)).as("nor the cart of the order's own shopper").isEmpty();
  }

  /** A5: lines off sale are named, and the others go in. */
  @Test
  void linesThatAreNoLongerOnSaleAreNamed() {
    String number = theOrder();
    store.switchOff(store.productOf(blue, database), blue, "GALAXY-A56-BL", 31_999_00L, "Blue");
    store.archive(store.productOf(cover, database));

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number))
        .containsOnly(Map.entry(black, "PUT_IN"), Map.entry(blue, "NOT_ON_SALE"), Map.entry(cover, "NOT_ON_SALE"));
    assertThat(bought.required("inCart").asInt()).isEqualTo(1);
    assertThat(bought.required("leftOut").asInt()).isEqualTo(2);
    assertThat(cartOf(shopper)).containsOnlyKeys(black);
  }

  /** A6: a line with nothing to buy is named, and the others go in. */
  @Test
  void aLineOutOfStockIsNamed() {
    String number = theOrder();
    store.lose(blue, 19);

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number))
        .containsOnly(Map.entry(black, "PUT_IN"), Map.entry(blue, "OUT_OF_STOCK"), Map.entry(cover, "PUT_IN"));
    assertThat(cartOf(shopper)).containsOnlyKeys(black, cover);
  }

  /** A7: fewer in stock than the line goes in all the same, and the cart says so without a number. */
  @Test
  void aLineWithFewerInStockGoesInAndSaysSo() {
    String number = theOrder();
    store.lose(cover, 16);

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number)).containsEntry(cover, "PUT_IN fewer").containsEntry(black, "PUT_IN");
    assertThat(cartOf(shopper)).containsEntry(cover, "3 seen at 2999900");
    assertThat(lineOf(read(shopper.browser()), cover).required("stock").asString()).isEqualTo("SHORT_OF_STOCK");
  }

  /** A8: the cart keeps the larger quantity, never the sum, and the lower of the two prices seen. */
  @Test
  void aLineInTheCartKeepsTheLargerQuantity() {
    String number = theOrder();
    add(shopper.browser(), cover, 5);
    // Seen at more than the order's price, as on a page from before a fall in price.
    Answer seen = shopper.browser().post(Store.ITEMS, Map.of("sku", black, "quantity", 1, "priceSeenPaise", 30_999_00L));
    assertThat(seen.status()).as(seen.body()).isEqualTo(200);
    assertThat(cartOf(shopper)).containsEntry(black, "1 seen at 3099900");

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number))
        .containsOnly(Map.entry(black, "PUT_IN"), Map.entry(blue, "PUT_IN"), Map.entry(cover, "ALREADY_IN_CART"));
    Map<String, String> cart = cartOf(shopper);
    assertThat(cart).containsEntry(cover, "5 seen at 2999900").containsEntry(black, "2 seen at 2999900");
    assertThat(cart).containsEntry(blue, "1 seen at 3199900");
  }

  /** A9: a second press changes nothing, not even the cart's time of change. */
  @Test
  void aSecondPressChangesNothing() {
    String number = theOrder();
    bought(buyAgain(shopper.browser(), number));
    Map<String, String> after = cartOf(shopper);
    String changed = changedAt(shopper);

    JsonNode again = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(again, number).values()).containsOnly("ALREADY_IN_CART");
    assertThat(again.required("inCart").asInt()).isEqualTo(3);
    assertThat(cartOf(shopper)).isEqualTo(after);
    assertThat(changedAt(shopper)).isEqualTo(changed);
  }

  /** A10: ten presses at the same moment put each line in once, and exactly one of them put it in. */
  @Test
  void tenPressesAtOncePutEachLineInOnce() throws Exception {
    String number = theOrder();
    String session = shopper.browser().session();

    List<Answer> answers = atOnce(10, () -> buyAgain(new Browser(port).with(session), number));

    assertThat(answers).extracting(Answer::status).containsOnly(200);
    List<Map<String, String>> outcomes =
        answers.stream().map(answer -> outcomes(bought(answer), number)).toList();
    assertThat(outcomes.stream().filter(each -> each.values().stream().allMatch("PUT_IN"::equals))).hasSize(1);
    assertThat(outcomes.stream().filter(each -> each.values().stream().allMatch("ALREADY_IN_CART"::equals)))
        .hasSize(9);
    assertThat(cartOf(shopper))
        .containsOnly(
            Map.entry(black, "2 seen at 2999900"),
            Map.entry(blue, "1 seen at 3199900"),
            Map.entry(cover, "3 seen at 2999900"));
  }

  /** A11: a cart of 49 other versions takes the first line of the order, and names the other two. */
  @Test
  void aFullCartTakesWhatFitsInTheOrderOfTheOrder() {
    String number = theOrder();
    Shelf.copy(database, "Clear Case", 49);
    database.update(
        """
        INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at, price_seen_paise)
        SELECT cart.id, sku.id, 1, now() - interval '1 day', sku.price_paise
          FROM cart.carts cart, catalog.skus sku JOIN catalog.products product ON product.id = sku.product_id
         WHERE cart.user_id = ? AND product.name LIKE 'Clear Case %'
        """,
        shopper.id());
    assertThat(cartOf(shopper)).hasSize(49);
    List<String> skus = skusOf(number);

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(bought.required("lines").valueStream().map(line -> line.required("outcome").asString()))
        .containsExactly("PUT_IN", "CART_FULL", "CART_FULL");
    assertThat(cartOf(shopper)).hasSize(50).containsKey(skus.get(0)).doesNotContainKeys(skus.get(1), skus.get(2));
  }

  /** A12: a shopper without a cart gets one, with the lines. */
  @Test
  void aShopperWithoutACartGetsOne() {
    String number = theOrder();
    database.update("DELETE FROM cart.carts WHERE user_id = ?", shopper.id());

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(bought.required("inCart").asInt()).isEqualTo(3);
    assertThat(cartOf(shopper)).containsOnlyKeys(black, blue, cover);
  }

  /** A13: when nothing can go in, no cart is made. */
  @Test
  void nothingThatCanGoInMakesNoCart() {
    String number = theOrder();
    store.archive(store.productOf(black, database));
    store.archive(store.productOf(cover, database));
    database.update("DELETE FROM cart.carts WHERE user_id = ?", shopper.id());

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number).values()).containsOnly("NOT_ON_SALE");
    assertThat(bought.required("inCart").asInt()).isZero();
    assertThat(bought.required("leftOut").asInt()).isEqualTo(3);
    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts WHERE user_id = ?", Integer.class, shopper.id()))
        .isZero();
  }

  /** A14: one question to catalog and one to inventory, and one query of orders, for three lines and for ten. */
  @Test
  void tenLinesAskNoMoreThanThree() {
    String three = theOrder();
    Shelf.copy(database, "Clear Case", 9);
    List<String> copies =
        database.queryForList(
            """
            SELECT cast(sku.id AS text) FROM catalog.skus sku JOIN catalog.products product ON product.id = sku.product_id
             WHERE product.name LIKE 'Clear Case %'
            """,
            String.class);
    assertThat(copies).hasSize(9);
    for (String copy : copies) {
      store.receive(copy, 5);
      add(shopper.browser(), copy, 1);
    }
    add(shopper.browser(), black, 1);
    String ten = placedOnline(shopper);
    assertThat(skusOf(ten)).hasSize(10);

    List<Object> ofThree = asked(three);
    List<Object> ofTen = asked(ten);

    assertThat(ofTen).isEqualTo(ofThree);
    @SuppressWarnings("unchecked")
    List<String> services = (List<String>) ofThree.get(1);
    // The filter of sessions asks who is signed in, and catalog asks media once for the pictures of all versions.
    assertThat(services)
        .containsExactly(
            "Sessions.whoIs", "CartForOthers.putIn", "Catalog.versions", "Pictures.picturesWith", "Inventory.available");
    assertThat(ofThree.get(0)).as("queries of the schema orders").isEqualTo(1L);
  }

  /** A15: buying again changes nothing of the order, and holds no stock. */
  @Test
  void theOrderAndTheStockStayAsTheyAre() {
    String number = theOrder();
    String before = everythingOf(number);
    List<String> stock = List.of(stockOf(database, black), stockOf(database, blue), stockOf(database, cover));

    bought(buyAgain(shopper.browser(), number));

    assertThat(everythingOf(number)).isEqualTo(before);
    assertThat(List.of(stockOf(database, black), stockOf(database, blue), stockOf(database, cover)))
        .isEqualTo(stock);
  }

  /** A16: nobody signed in. */
  @Test
  void somebodySignedOutIsAskedToSignIn() {
    String number = theOrder();

    Answer answer = buyAgain(new Browser(port), number);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.code()).isEqualTo("unauthenticated");
  }

  /** A17: the lines of a cancelled order go in as any order's. */
  @Test
  void aCancelledOrderCanBeBoughtAgain() {
    String number = theOrder();
    new OrderWalk(database, transactions, states)
        .walked(
            new OrderWalk.Placed(new OrderId(idOf(database, number)), number, new UserId(shopper.id())),
            OrderStatus.CANCELLED,
            false,
            ADMIN);

    JsonNode bought = bought(buyAgain(shopper.browser(), number));

    assertThat(outcomes(bought, number).values()).containsOnly("PUT_IN");
  }

  // Helpers.

  /**
   * An order paid online of three covers, one blue phone and two black ones, placed as the checkout page places it.
   * Its lines stand the other way round from the order in which the versions were made, so a cart that sorts its lines
   * by their ids shows them in another order than the order's.
   */
  private String theOrder() {
    add(shopper.browser(), black, 2);
    add(shopper.browser(), blue, 1);
    add(shopper.browser(), cover, 3);
    return placedOnline(shopper);
  }

  private String placedOnline(Person who) {
    long total = totalOf(who.browser(), home, "ONLINE");
    return placed(place(who.browser(), UUID.randomUUID().toString(), home, "ONLINE", total))
        .required("number")
        .asString();
  }

  private static Answer buyAgain(Browser browser, String number) {
    return browser.call("POST", "/api/v1/orders/" + number + "/buy-again");
  }

  private static JsonNode bought(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The versions of the order, in its order. */
  private List<String> skusOf(String number) {
    return database.queryForList(
        """
        SELECT cast(item.sku_id AS text) FROM orders.order_items item JOIN orders.orders o ON o.id = item.order_id
         WHERE o.number = ? ORDER BY item.position
        """,
        String.class,
        number);
  }

  private int quantityOf(String sku) {
    return sku.equals(black) ? 2 : sku.equals(blue) ? 1 : 3;
  }

  private long unitPriceOf(String number, String sku) {
    return database.queryForObject(
        """
        SELECT item.unit_price_paise FROM orders.order_items item JOIN orders.orders o ON o.id = item.order_id
         WHERE o.number = ? AND item.sku_id = ?::uuid
        """,
        Long.class,
        number,
        sku);
  }

  /** What the answer says of each line, by its version: such as "PUT_IN", or "PUT_IN fewer". */
  private Map<String, String> outcomes(JsonNode bought, String number) {
    List<String> skus = skusOf(number);
    JsonNode lines = bought.required("lines");
    assertThat(lines).hasSize(skus.size());
    var outcomes = new LinkedHashMap<String, String>();
    for (int i = 0; i < skus.size(); i++) {
      JsonNode line = lines.get(i);
      outcomes.put(
          skus.get(i),
          line.required("outcome").asString() + (line.required("fewerInStock").asBoolean() ? " fewer" : ""));
    }
    return outcomes;
  }

  /** The shopper's cart as its rows hold it, the newest first: each version as "2 seen at 2999900". */
  private Map<String, String> cartOf(Person who) {
    var lines = new LinkedHashMap<String, String>();
    database.query(
        """
        SELECT cast(item.sku_id AS text) AS sku, item.quantity, item.price_seen_paise
          FROM cart.cart_items item JOIN cart.carts cart ON cart.id = item.cart_id
         WHERE cart.user_id = ? ORDER BY item.added_at DESC, item.sku_id
        """,
        row -> {
          lines.put(
              row.getString("sku"), row.getInt("quantity") + " seen at " + row.getLong("price_seen_paise"));
        },
        who.id());
    return lines;
  }

  private String changedAt(Person who) {
    return database.queryForObject(
        "SELECT cast(changed_at AS text) FROM cart.carts WHERE user_id = ?", String.class, who.id());
  }

  private JsonNode read(Browser browser) {
    Answer answer = browser.get(CART);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static JsonNode lineOf(JsonNode cart, String sku) {
    return cart.required("lines").valueStream()
        .filter(line -> line.required("sku").asString().equals(sku))
        .findFirst()
        .orElseThrow();
  }

  /** The order's row, its lines and its history, as text. */
  private String everythingOf(String number) {
    UUID order = idOf(database, number);
    return database.queryForObject("SELECT row_to_json(o)::text FROM orders.orders o WHERE id = ?", String.class, order)
        + database.queryForList(
            "SELECT row_to_json(i)::text FROM orders.order_items i WHERE order_id = ? ORDER BY position",
            String.class,
            order)
        + database.queryForList(
            "SELECT row_to_json(h)::text FROM orders.order_status_history h WHERE order_id = ? ORDER BY at, id",
            String.class,
            order);
  }

  /** How many queries of the schema orders one press takes, and which services it asks what. */
  private List<Object> asked(String number) {
    var services = new ArrayList<String>();
    long queries =
        statements.causedBy(
            () ->
                services.addAll(
                    calls.causedBy(() -> assertThat(buyAgain(shopper.browser(), number).status()).isEqualTo(200))),
            "orders");
    return List.of(queries, services);
  }

  private static List<Answer> atOnce(int times, Supplier<Answer> call) throws Exception {
    var start = new CyclicBarrier(times);
    var answers = new ArrayList<Answer>();
    try (var pool = Executors.newFixedThreadPool(times)) {
      var running = new ArrayList<Future<Answer>>();
      for (int i = 0; i < times; i++) {
        running.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.get();
                }));
      }
      for (Future<Answer> answer : running) {
        answers.add(answer.get());
      }
    }
    return answers;
  }
}
