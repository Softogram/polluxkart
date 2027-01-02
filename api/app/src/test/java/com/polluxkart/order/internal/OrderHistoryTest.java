package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.JSON;
import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * The history of a shopper's orders and the history of one order (#136): each shopper sees only their own, every order
 * stands on exactly one page however many there are, and a page costs one query. The ids are those of the test plan,
 * docs/design/test/issue-136-shopper-order-history.md.
 *
 * <p>Most orders are written as placing writes them, by {@link OrderWalk}, for real accounts of the test: a shopper
 * may hold only two open orders in cash, and every order through checkout needs stock and a cart. H8 and D1 place
 * theirs through checkout, as the checkout page does.
 */
@IntegrationTest
class OrderHistoryTest {

  private static final String ORDERS = "/api/v1/orders";

  /** Pincodes that no other test uses: 400000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(400_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private Statements statements;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private OrderWalk walk;

  @BeforeEach
  void walks() {
    walk = new OrderWalk(database, transactions, states);
  }

  @AfterEach
  void asANewShopHasIt() {
    Areas.asANewShopHasThem(database);
  }

  /** H1: each shopper's list holds exactly their own orders, the newest first, with the fields of the design. */
  @Test
  void eachShopperListsOnlyTheirOwnOrders() {
    Person a = people.shopper(port);
    Person b = people.shopper(port);
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    List<String> ofA = new ArrayList<>();
    List<String> ofB = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      ofA.add(placedAt(a, now.minusSeconds(60 - i)).number());
      if (i < 2) {
        ofB.add(placedAt(b, now.minusSeconds(30 - i)).number());
      }
    }

    JsonNode listOfA = list(a.browser(), "");
    JsonNode listOfB = list(b.browser(), "");

    assertThat(listOfA.propertyNames()).containsExactly("items", "page", "size", "totalItems", "totalPages");
    assertThat(numbersIn(listOfA)).containsExactly(ofA.get(2), ofA.get(1), ofA.get(0));
    assertThat(numbersIn(listOfB)).containsExactly(ofB.get(1), ofB.get(0));
    assertThat(listOfA.required("page").asInt()).isEqualTo(1);
    assertThat(listOfA.required("size").asInt()).isEqualTo(10);
    assertThat(listOfA.required("totalItems").asLong()).isEqualTo(3);
    assertThat(listOfA.required("totalPages").asInt()).isEqualTo(1);
    assertThat(listOfB.required("totalItems").asLong()).isEqualTo(2);
    JsonNode item = listOfA.required("items").get(0);
    assertThat(item.propertyNames())
        .containsExactly("number", "placedAt", "status", "units", "totalPaise", "lines", "first");
    assertThat(Instant.parse(item.required("placedAt").asString())).isEqualTo(now.minusSeconds(58));
    assertThat(item.required("status").asString()).isEqualTo("PENDING_PAYMENT");
    assertThat(item.required("units").asInt()).isEqualTo(1);
    assertThat(item.required("totalPaise").asLong()).isEqualTo(2_999_900L);
    assertThat(item.required("lines").asInt()).isEqualTo(1);
    assertThat(JSON.writeValueAsString(item.required("first")))
        .isEqualTo("{\"name\":\"Galaxy A56\",\"brand\":\"Samsung\",\"choices\":\"Black\",\"picture\":null}");
  }

  /** H2: 23 orders on pages of ten, ten and three, every order once and in the order of time. */
  @Test
  void manyOrdersStandEachOnExactlyOnePage() {
    Person shopper = people.shopper(port);
    Instant start = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(3600);
    List<String> placed = new ArrayList<>();
    for (int i = 0; i < 23; i++) {
      placed.add(placedAt(shopper, start.plusSeconds(i)).number());
    }

    List<JsonNode> pages = IntStream.rangeClosed(1, 3).mapToObj(page -> list(shopper.browser(), "?page=" + page)).toList();

    assertThat(pages).extracting(page -> page.required("items").size()).containsExactly(10, 10, 3);
    for (JsonNode page : pages) {
      assertThat(page.required("totalItems").asLong()).isEqualTo(23);
      assertThat(page.required("totalPages").asInt()).isEqualTo(3);
    }
    List<String> read = pages.stream().flatMap(page -> numbersIn(page).stream()).toList();
    assertThat(read).as("every order once, the newest first").containsExactlyElementsOf(placed.reversed());
  }

  /**
   * H3: twelve orders of one moment, read five at a time, twice. Only the ids put them in order, as PostgreSQL orders
   * a uuid: by its bytes, which is the order of its text.
   */
  @Test
  void ordersOfOneMomentKeepTheirPlaces() {
    Person shopper = people.shopper(port);
    Instant moment = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(7200);
    List<Placed> placed = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      // Ids on both sides of the first bit, which Java's own order of UUIDs would put the other way round.
      String first = i % 2 == 0 ? "1" : "f";
      UUID id = UUID.fromString(first + UUID.randomUUID().toString().substring(1));
      placed.add(walk.placedAt(false, new UserId(shopper.id()), moment, id));
    }
    List<String> expected =
        placed.stream()
            .sorted(Comparator.comparing((Placed order) -> order.id().value().toString()).reversed())
            .map(Placed::number)
            .toList();

    for (int round = 0; round < 2; round++) {
      List<String> read = new ArrayList<>();
      for (int page = 1; page <= 3; page++) {
        JsonNode answer = list(shopper.browser(), "?page=" + page + "&size=5");
        assertThat(answer.required("page").asInt()).isEqualTo(page);
        assertThat(answer.required("size").asInt()).isEqualTo(5);
        assertThat(answer.required("totalPages").asInt()).isEqualTo(3);
        read.addAll(numbersIn(answer));
      }
      assertThat(read).as("round %d", round).containsExactlyElementsOf(expected);
    }
  }

  /** H4: a page behind the last one, and a shopper without an order. */
  @Test
  void aPageBehindTheLastHasNoItemsButTheTrueCount() {
    Person shopper = people.shopper(port);
    for (int i = 0; i < 3; i++) {
      placedAt(shopper, Instant.now().minusSeconds(10 + i));
    }

    JsonNode behind = list(shopper.browser(), "?page=5");
    JsonNode none = list(people.shopper(port).browser(), "");

    assertThat(behind.required("items")).isEmpty();
    assertThat(behind.required("page").asInt()).isEqualTo(5);
    assertThat(behind.required("totalItems").asLong()).isEqualTo(3);
    assertThat(behind.required("totalPages").asInt()).isEqualTo(1);
    assertThat(none.required("items")).isEmpty();
    assertThat(none.required("totalItems").asLong()).isZero();
    assertThat(none.required("totalPages").asInt()).isZero();
  }

  /** H5: what the list does not take. */
  @ParameterizedTest
  @ValueSource(strings = {"page=0", "page=-1", "page=abc", "page=10001", "size=0", "size=101", "size=abc"})
  void theListRefusesWhatItDoesNotTake(String query) {
    Browser shopper = people.shopper(port).browser();

    Answer answer = shopper.get(ORDERS + "?" + query);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(list(shopper, "?size=100&page=10000").required("items")).isEmpty();
  }

  /** H6: one query of orders for a page, for 2 orders as for 25, and none of another service. */
  @Test
  void aPageIsReadWithOneQueryHoweverManyOrders() {
    Person few = people.shopper(port);
    Person many = people.shopper(port);
    for (int i = 0; i < 25; i++) {
      placedAt(many, Instant.now().minusSeconds(100 + i));
      if (i < 2) {
        placedAt(few, Instant.now().minusSeconds(100 + i));
      }
    }

    long ofFew = statements.causedBy(() -> list(few.browser(), ""), "orders");
    long ofMany = statements.causedBy(() -> list(many.browser(), ""), "orders");
    long ofTheLast = statements.causedBy(() -> list(many.browser(), "?page=3"), "orders");

    assertThat(ofFew).isEqualTo(1);
    assertThat(ofMany).isEqualTo(1);
    assertThat(ofTheLast).isEqualTo(1);
    assertThat(statements.causedBy(() -> list(many.browser(), ""), "catalog", "inventory", "cart", "media"))
        .as("the order keeps everything that the list shows")
        .isZero();
  }

  /** H7: nobody signed in. */
  @Test
  void somebodySignedOutIsAskedToSignIn() {
    placedAt(people.shopper(port), Instant.now());

    Answer answer = new Browser(port).get(ORDERS);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.code()).isEqualTo("unauthenticated");
  }

  /**
   * H8, D1: an order of three lines through checkout is listed with its first line and its count of lines, and its
   * page has its payment status and the step of its placing. A renamed product stays as it was bought.
   */
  @Test
  void anOrderThroughCheckoutIsListedAsItWasSaved() {
    var shop = aShopInLucknow();
    Person shopper = people.shopper(port);
    Browser browser = shopper.browser();
    add(browser, shop.cover(), 1);
    add(browser, shop.black(), 2);
    add(browser, shop.blue(), 1);
    String home = address(browser, "UTTAR_PRADESH", shop.lucknow());
    long total = totalOf(browser, home, "ONLINE");
    String number =
        placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total)).required("number").asString();

    UUID id = idOf(database, number);
    Map<String, Object> firstSaved =
        database.queryForMap(
            """
            SELECT sku_id::text AS sku, name, brand, choices, picture ->> 'alt' AS alt
              FROM orders.order_items WHERE order_id = ? AND position = 1
            """,
            id);
    shop.store().rename(shop.store().productOf((String) firstSaved.get("sku"), database), "Renamed later");
    JsonNode item = list(browser, "").required("items").get(0);
    JsonNode order = read(browser, number);

    Map<String, Object> saved = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", id);
    assertThat(item.required("number").asString()).isEqualTo(number);
    assertThat(item.required("lines").asInt()).isEqualTo(3);
    assertThat(item.required("units").asInt()).isEqualTo(4).isEqualTo(saved.get("units"));
    assertThat(item.required("totalPaise").asLong()).isEqualTo(total).isEqualTo(saved.get("total_paise"));
    assertThat(item.required("placedAt").asString())
        .isEqualTo(((Timestamp) saved.get("placed_at")).toInstant().toString());
    JsonNode first = item.required("first");
    assertThat(first.required("name").asString()).as("as it was bought").isEqualTo(firstSaved.get("name"));
    assertThat(first.required("name").asString()).isNotEqualTo("Renamed later");
    assertThat(first.required("brand").asString()).isEqualTo(firstSaved.get("brand"));
    assertThat(first.required("choices").asString()).isEqualTo(firstSaved.get("choices"));
    assertThat(firstSaved.get("alt")).as("the first line has a picture").isNotNull();
    assertThat(first.required("picture").required("alt").asString()).isEqualTo(firstSaved.get("alt"));
    assertThat(first.required("picture").required("files")).isNotEmpty();

    assertThat(order.required("paymentStatus").asString()).isEqualTo("AWAITING").isEqualTo(saved.get("payment_status"));
    JsonNode history = order.required("history");
    assertThat(history).hasSize(1);
    assertThat(history.get(0).propertyNames()).containsExactly("from", "to", "at", "deliveredOn");
    assertThat(history.get(0).required("deliveredOn").isNull()).as("only a delivery has a day, #455").isTrue();
    assertThat(history.get(0).required("from").isNull()).isTrue();
    assertThat(history.get(0).required("to").asString()).isEqualTo("PENDING_PAYMENT");
    assertThat(history.get(0).required("at").asString()).isEqualTo(item.required("placedAt").asString());
  }

  /** H9: an online order that was never paid and is cancelled is still in the list. */
  @Test
  void aCancelledOrderStaysInTheList() {
    Person shopper = people.shopper(port);
    Placed order = walk.at(OrderStatus.CANCELLED, false, new UserId(shopper.id()), ADMIN);

    JsonNode item = list(shopper.browser(), "").required("items").get(0);

    assertThat(item.required("number").asString()).isEqualTo(order.number());
    assertThat(item.required("status").asString()).isEqualTo("CANCELLED");
  }

  /** D2: every move of an order paid in cash, oldest first, with none of the admin's note. */
  @Test
  void theHistoryHoldsEveryMoveAndNoNote() {
    Person shopper = people.shopper(port);
    Placed order = walk.at(OrderStatus.SHIPPED, true, new UserId(shopper.id()), ADMIN);

    JsonNode read = read(shopper.browser(), order.number());

    assertThat(stepsOf(read)).containsExactly("- CONFIRMED", "CONFIRMED PACKED", "PACKED SHIPPED");
    assertThat(read.required("status").asString()).isEqualTo("SHIPPED");
    assertThat(read.required("paymentStatus").asString()).isEqualTo("COD_PENDING");
    List<Instant> times =
        database.queryForList(
            "SELECT at FROM orders.order_status_history WHERE order_id = ? ORDER BY at, id",
            Timestamp.class,
            order.id().value())
            .stream()
            .map(Timestamp::toInstant)
            .toList();
    assertThat(read.required("history").valueStream().map(step -> Instant.parse(step.required("at").asString())))
        .containsExactlyElementsOf(times);
    assertThat(JSON.writeValueAsString(read))
        .doesNotContain(OrderWalk.NOTE, ADMIN.value().toString(), "ADMIN", "SYSTEM");
  }

  /** D3: an order paid online, then confirmed by the shop. */
  @Test
  void aPaymentIsAStepOfItsOwn() {
    Person shopper = people.shopper(port);
    Placed order = walk.at(OrderStatus.CONFIRMED, false, new UserId(shopper.id()), ADMIN);

    JsonNode read = read(shopper.browser(), order.number());

    assertThat(stepsOf(read)).containsExactly("- PENDING_PAYMENT", "PENDING_PAYMENT CONFIRMED");
    assertThat(read.required("paymentStatus").asString())
        .isEqualTo(
            database.queryForObject(
                "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value()));
  }

  /** D4: another shopper learns nothing of a walked order. */
  @Test
  void anotherShopperGetsNoneOfTheHistory() {
    Person shopper = people.shopper(port);
    Placed order = walk.at(OrderStatus.SHIPPED, true, new UserId(shopper.id()), ADMIN);
    Browser stranger = people.shopper(port).browser();

    Answer theirs = stranger.get(ORDERS + "/" + order.number());

    assertThat(theirs.status()).isEqualTo(404);
    assertThat(theirs.code()).isEqualTo("order_not_found");
    assertThat(theirs.body()).doesNotContain(order.number(), "SHIPPED", "PACKED");
    assertThat(list(stranger, "").required("items")).isEmpty();
  }

  /**
   * D5: two moves of one moment come in the order that they were written, by the id of the row, which PostgreSQL
   * makes from the time. The second row is written as the shop writes one, with the moment of the first.
   */
  @Test
  void movesOfOneMomentKeepTheirOrder() {
    Person shopper = people.shopper(port);
    Instant moment = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(600);
    Placed order = walk.placedAt(true, new UserId(shopper.id()), moment, UUID.randomUUID());
    database.update(
        """
        INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at, move_key)
        VALUES (?, 'CONFIRMED', 'PACKED', 'ADMIN', ?, ?, ?)
        """,
        order.id().value(),
        ADMIN.value(),
        Timestamp.from(moment),
        UUID.randomUUID());

    for (int round = 0; round < 3; round++) {
      JsonNode read = read(shopper.browser(), order.number());
      assertThat(stepsOf(read)).containsExactly("- CONFIRMED", "CONFIRMED PACKED");
      assertThat(read.required("history").valueStream().map(step -> step.required("at").asString()).distinct())
          .containsExactly(moment.toString());
    }
  }

  /** A shop with two phones and a cover in stock, which delivers in Lucknow. */
  private Shop aShopInLucknow() {
    Store store = new Store(people.admin(port).browser(), database);
    List<String> phone = store.phone("Galaxy A56");
    String cover = store.cover("Clear Case");
    for (String sku : List.of(phone.get(0), phone.get(1), cover)) {
      store.receive(sku, 20);
    }
    String lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    return new Shop(store, phone.get(0), phone.get(1), cover, lucknow);
  }

  private record Shop(Store store, String black, String blue, String cover, String lucknow) {}

  /** An order of this shopper waiting for its payment online, placed at this moment. */
  private Placed placedAt(Person shopper, Instant when) {
    return walk.placedAt(false, new UserId(shopper.id()), when, UUID.randomUUID());
  }

  private static JsonNode list(Browser shopper, String query) {
    Answer answer = shopper.get(ORDERS + query);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static JsonNode read(Browser shopper, String number) {
    Answer answer = shopper.get(ORDERS + "/" + number);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<String> numbersIn(JsonNode list) {
    return list.required("items").valueStream().map(item -> item.required("number").asString()).toList();
  }

  /** Each step as "from to", with "-" for the first one's missing from. */
  private static List<String> stepsOf(JsonNode order) {
    return order.required("history").valueStream()
        .map(
            step ->
                (step.required("from").isNull() ? "-" : step.required("from").asString())
                    + " "
                    + step.required("to").asString())
        .toList();
  }
}
