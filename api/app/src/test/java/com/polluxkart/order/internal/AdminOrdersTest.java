package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.JSON;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.UserId;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * Orders in admin (#147): every order of the shop, found by any filter alone or together, in a stable order of pages
 * both ways, with no person in the list and everything to pack it on the page of one order, with one query for a page
 * and three for an order. The ids are those of the test plan, docs/design/test/issue-147-admin-order-list-and-detail.md.
 *
 * <p>The list sees every order of the shared test database. So each test places its orders on India days of its own,
 * in 2041 and later, and names them in {@code from} and {@code to}, or names a shopper of its own.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class AdminOrdersTest {

  private static final String ORDERS = "/api/v1/admin/orders";

  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  /** The days that the tests of this class take, ten for each, so that no two share one. */
  private static final AtomicInteger NEXT_DAY = new AtomicInteger();

  /** The schemas that these reads must never ask: identity's is the session's of each request. */
  private static final String[] ANY_OTHER = {"catalog", "inventory", "cart", "media", "promotion", "shipping", "audit"};

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private Statements statements;

  private OrderWalk walk;
  private Person admin;

  @BeforeEach
  void walks() {
    walk = new OrderWalk(database, transactions, states);
    admin = people.admin(port);
  }

  /** L1: the list names each order with the fields of the design, and no person. */
  @Test
  void theListNamesEachOrderAndNoPerson() {
    LocalDate day = ownDay();
    Person a = people.shopper(port);
    Person b = people.shopper(port);
    Placed online = walk.placedAt(false, idOf(a), noonOf(day), UUID.randomUUID());
    Placed cash = walk.placedAt(true, idOf(a), noonOf(day).plusSeconds(60), UUID.randomUUID());
    Placed ofB = walk.placedAt(false, idOf(b), noonOf(day).plusSeconds(120), UUID.randomUUID());

    JsonNode list = list(onlyOn(day));

    assertThat(list.propertyNames()).containsExactly("items", "page", "size", "totalItems", "totalPages");
    assertThat(numbersIn(list)).containsExactly(ofB.number(), cash.number(), online.number());
    assertThat(list.required("page").asInt()).isEqualTo(1);
    assertThat(list.required("size").asInt()).isEqualTo(50);
    assertThat(list.required("totalItems").asLong()).isEqualTo(3);
    assertThat(list.required("totalPages").asInt()).isEqualTo(1);
    JsonNode item = list.required("items").get(1);
    assertThat(item.propertyNames())
        .containsExactly(
            "number", "placedAt", "status", "paymentMethod", "paymentStatus", "units", "totalPaise", "lines", "first");
    Map<String, Object> row = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", cash.id().value());
    assertThat(Instant.parse(item.required("placedAt").asString()))
        .isEqualTo(((Timestamp) row.get("placed_at")).toInstant());
    assertThat(item.required("status").asString()).isEqualTo("CONFIRMED").isEqualTo(row.get("status"));
    assertThat(item.required("paymentMethod").asString()).isEqualTo("CASH_ON_DELIVERY");
    assertThat(item.required("paymentStatus").asString()).isEqualTo("COD_PENDING");
    assertThat(item.required("units").asInt()).isEqualTo(1).isEqualTo(row.get("units"));
    assertThat(item.required("totalPaise").asLong()).isEqualTo(2_999_900L).isEqualTo(row.get("total_paise"));
    assertThat(item.required("lines").asInt()).isEqualTo(1);
    assertThat(JSON.writeValueAsString(item.required("first")))
        .isEqualTo("{\"name\":\"Galaxy A56\",\"brand\":\"Samsung\",\"choices\":\"Black\",\"picture\":null}");
    assertThat(JSON.writeValueAsString(list))
        .as("the list names no person: whoever packs opens the order")
        .doesNotContain(
            "Priya", "9876543210", "Lotus", "Lucknow", "226001", a.id().toString(), b.id().toString(), "PRADESH");
  }

  /** L1: the first line of an order is the first of the cart, with the count of its lines and things. */
  @Test
  void theFirstLineIsTheFirstOfTheCart() {
    LocalDate day = ownDay();
    walk.placedAt(idOf(people.shopper(port)), noonOf(day), 3, false, false);

    JsonNode item = list(onlyOn(day)).required("items").get(0);

    assertThat(item.required("lines").asInt()).isEqualTo(3);
    assertThat(item.required("units").asInt()).isEqualTo(3);
    assertThat(item.required("totalPaise").asLong()).isEqualTo(3 * 2_999_900L);
    assertThat(item.required("first").required("name").asString()).isEqualTo("Galaxy A56 1");
  }

  /**
   * L1 (#424): the first line brings the picture that its version had when the order was placed, as the shopper's list
   * does (#136), with every size and its words, and the query stays one.
   */
  @Test
  void theFirstLineBringsItsPicture() {
    LocalDate day = ownDay();
    walk.placedAt(
        idOf(people.shopper(port)),
        noonOf(day),
        2,
        false,
        false,
        """
        {"files": [{"address": "https://media.example/a-320.jpg", "width": 320, "height": 320},
                   {"address": "https://media.example/a-640.jpg", "width": 640, "height": 640}],
         "alt": "Galaxy A56 in black, from the front"}
        """);

    JsonNode first = list(onlyOn(day)).required("items").get(0).required("first");

    assertThat(first.propertyNames()).containsExactly("name", "brand", "choices", "picture");
    assertThat(JSON.writeValueAsString(first.required("picture")))
        .isEqualTo(
            "{\"files\":[{\"address\":\"https://media.example/a-320.jpg\",\"width\":320,\"height\":320},"
                + "{\"address\":\"https://media.example/a-640.jpg\",\"width\":640,\"height\":640}],"
                + "\"alt\":\"Galaxy A56 in black, from the front\"}");
  }

  /** L2: ties and pages, the newest first and the oldest first, each read twice. */
  @Test
  void everyOrderStandsOnExactlyOnePageBothWays() {
    LocalDate day = ownDay();
    UserId shopper = idOf(people.shopper(port));
    Instant noon = noonOf(day);
    List<Placed> placed = new ArrayList<>();
    List<Moment> moments = new ArrayList<>();
    for (int i = 0; i < 15; i++) {
      // Twelve of one moment, with ids on both sides of the first bit, and three a second apart.
      Instant when = i < 12 ? noon : noon.plusSeconds(i - 11);
      UUID id = UUID.fromString((i % 2 == 0 ? "1" : "e") + UUID.randomUUID().toString().substring(1));
      Placed order = walk.placedAt(false, shopper, when, id);
      placed.add(order);
      moments.add(new Moment(order.number(), when, id));
    }
    // PostgreSQL orders a uuid by its bytes, which is the order of its text.
    List<String> newest =
        moments.stream()
            .sorted(Comparator.comparing(Moment::at).thenComparing(m -> m.id().toString()).reversed())
            .map(Moment::number)
            .toList();

    for (int round = 0; round < 2; round++) {
      List<String> newestFirst = new ArrayList<>();
      List<String> oldestFirst = new ArrayList<>();
      for (int page = 1; page <= 3; page++) {
        newestFirst.addAll(numbersIn(list(onlyOn(day) + "&size=5&page=" + page)));
        oldestFirst.addAll(numbersIn(list(onlyOn(day) + "&size=5&sort=OLDEST&page=" + page)));
      }
      assertThat(newestFirst).as("round %d", round).containsExactlyElementsOf(newest);
      List<String> turned = new ArrayList<>(newest);
      Collections.reverse(turned);
      assertThat(oldestFirst).as("round %d", round).containsExactlyElementsOf(turned);
    }
    assertThat(placed).hasSize(15);
  }

  private record Moment(String number, Instant at, UUID id) {}

  /** L3: each filter alone finds exactly the orders of the day that hold it. */
  @Test
  void eachFilterAloneFindsExactlyItsOrders() {
    LocalDate day = ownDay();
    Person a = people.shopper(port);
    Instant noon = noonOf(day);
    Placed waiting = walk.placedAt(false, idOf(a), noon, UUID.randomUUID());
    Placed inCash = walk.placedAt(true, idOf(people.shopper(port)), noon.plusSeconds(1), UUID.randomUUID());
    Placed paid =
        walk.walked(
            walk.placedAt(false, idOf(a), noon.plusSeconds(2), UUID.randomUUID()),
            OrderStatus.CONFIRMED,
            false,
            idOf(admin));
    Placed shipped =
        walk.walked(
            walk.placedAt(true, idOf(people.shopper(port)), noon.plusSeconds(3), UUID.randomUUID()),
            OrderStatus.SHIPPED,
            true,
            idOf(admin));

    assertThat(found(onlyOn(day) + "&status=CONFIRMED")).containsExactly(paid.number(), inCash.number());
    assertThat(found(onlyOn(day) + "&status=SHIPPED")).containsExactly(shipped.number());
    assertThat(found(onlyOn(day) + "&status=PENDING_PAYMENT")).containsExactly(waiting.number());
    assertThat(found(onlyOn(day) + "&status=DELIVERED")).isEmpty();
    assertThat(found(onlyOn(day) + "&paymentMethod=CASH_ON_DELIVERY"))
        .containsExactly(shipped.number(), inCash.number());
    assertThat(found(onlyOn(day) + "&paymentMethod=ONLINE")).containsExactly(paid.number(), waiting.number());
    assertThat(found(onlyOn(day) + "&paymentStatus=COD_PENDING"))
        .containsExactly(shipped.number(), inCash.number());
    assertThat(found(onlyOn(day) + "&paymentStatus=" + paymentStatusOf(paid)))
        .as("the payment status that the shop's move gave it")
        .contains(paid.number())
        .doesNotContain(inCash.number(), shipped.number());
    assertThat(found(onlyOn(day) + "&paymentStatus=AWAITING")).contains(waiting.number()).doesNotContain(inCash.number());
    assertThat(found("shopper=" + a.id())).containsExactly(paid.number(), waiting.number());
  }

  /** L4: a part of the number in any letters, the whole number, and the orders of another shopper only. */
  @Test
  void aPartOfTheNumberAndTheOrdersOfOneShopper() {
    LocalDate day = ownDay();
    Person a = people.shopper(port);
    Person b = people.shopper(port);
    Placed first = walk.placedAt(false, idOf(a), noonOf(day), UUID.randomUUID());
    Placed second = walk.placedAt(false, idOf(a), noonOf(day).plusSeconds(1), UUID.randomUUID());
    Placed ofB = walk.placedAt(false, idOf(b), noonOf(day).plusSeconds(2), UUID.randomUUID());
    String number = first.number();

    assertThat(found("number=" + encoded(number))).containsExactly(number);
    assertThat(found("number=" + encoded(number.toLowerCase(Locale.ROOT)))).containsExactly(number);
    assertThat(found(onlyOn(day) + "&number=" + encoded(number.substring(2).toLowerCase(Locale.ROOT))))
        .containsExactly(number);
    assertThat(found(onlyOn(day) + "&number=" + encoded(number.substring(0, 7).toLowerCase(Locale.ROOT))))
        .as("the letters, the year and the month")
        .containsExactly(ofB.number(), second.number(), number);
    assertThat(found("number=" + encoded("  " + number + "  "))).as("spaces at the ends").containsExactly(number);
    assertThat(found("shopper=" + b.id())).containsExactly(ofB.number());
    assertThat(found("shopper=" + UUID.randomUUID())).isEmpty();
  }

  /** L5: the edge of an India day is 18:30 in UTC. */
  @Test
  void theEdgesOfAnIndiaDay() {
    LocalDate before = ownDay();
    LocalDate day = before.plusDays(1);
    UserId shopper = idOf(people.shopper(port));
    Instant midnight = day.atStartOfDay(INDIA).toInstant();
    assertThat(midnight.toString()).endsWith("T18:30:00Z");
    Placed late = walk.placedAt(false, shopper, midnight.minusMillis(1), UUID.randomUUID());
    Placed early = walk.placedAt(false, shopper, midnight, UUID.randomUUID());
    Placed lastOfTheDay =
        walk.placedAt(false, shopper, day.plusDays(1).atStartOfDay(INDIA).toInstant().minusMillis(1), UUID.randomUUID());

    assertThat(found(onlyOn(day))).containsExactly(lastOfTheDay.number(), early.number());
    assertThat(found(onlyOn(before))).containsExactly(late.number());
    assertThat(found("from=" + day + "&shopper=" + shopper.value()))
        .containsExactly(lastOfTheDay.number(), early.number());
    assertThat(found("to=" + before + "&shopper=" + shopper.value())).containsExactly(late.number());
  }

  /** L6: every filter at once. */
  @Test
  void everyFilterAtOnce() {
    LocalDate day = ownDay();
    Person a = people.shopper(port);
    Placed wanted = walk.placedAt(true, idOf(a), noonOf(day), UUID.randomUUID());
    walk.placedAt(false, idOf(a), noonOf(day).plusSeconds(1), UUID.randomUUID());
    walk.placedAt(true, idOf(people.shopper(port)), noonOf(day).plusSeconds(2), UUID.randomUUID());
    String all =
        "number="
            + encoded(wanted.number().substring(3))
            + "&status=CONFIRMED&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING&shopper="
            + a.id()
            + "&"
            + onlyOn(day)
            + "&sort=OLDEST";

    assertThat(found(all)).containsExactly(wanted.number());
    assertThat(found(all.replace("status=CONFIRMED", "status=PACKED"))).isEmpty();
    assertThat(found(all.replace("paymentMethod=CASH_ON_DELIVERY", "paymentMethod=ONLINE"))).isEmpty();
    assertThat(found(all.replace("from=" + day, "from=" + day.plusDays(1)))).isEmpty();
  }

  /** L7: a day until before the day from finds nothing, and is no mistake. */
  @Test
  void aToBeforeFromFindsNothing() {
    LocalDate day = ownDay();
    walk.placedAt(false, idOf(people.shopper(port)), noonOf(day), UUID.randomUUID());

    JsonNode list = list("from=" + day + "&to=" + day.minusDays(1));

    assertThat(list.required("items")).isEmpty();
    assertThat(list.required("totalItems").asLong()).isZero();
    assertThat(list.required("totalPages").asInt()).isZero();
  }

  /** L8: signs of SQL mean themselves, in the whole shop. */
  @ParameterizedTest
  @ValueSource(strings = {"%", "_", "'", "%%", "\\", "PK%", "2_12"})
  void signsInANumberMeanThemselves(String typed) {
    walk.placedAt(false, idOf(people.shopper(port)), noonOf(ownDay()), UUID.randomUUID());

    JsonNode list = list("number=" + encoded(typed));

    assertThat(list.required("items")).isEmpty();
    assertThat(list.required("totalItems").asLong()).isZero();
  }

  /** L9: a page behind the last one has no items, and the true count. */
  @Test
  void aPageBehindTheLastOne() {
    LocalDate day = ownDay();
    UserId shopper = idOf(people.shopper(port));
    for (int i = 0; i < 3; i++) {
      walk.placedAt(false, shopper, noonOf(day).plusSeconds(i), UUID.randomUUID());
    }

    JsonNode list = list(onlyOn(day) + "&size=5&page=2");

    assertThat(list.required("items")).isEmpty();
    assertThat(list.required("page").asInt()).isEqualTo(2);
    assertThat(list.required("totalItems").asLong()).isEqualTo(3);
    assertThat(list.required("totalPages").asInt()).isEqualTo(1);
  }

  /** L10: what the API refuses, and the edges that it takes. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "status=LOST",
        "status=confirmed",
        "paymentMethod=CARD",
        "paymentStatus=PAID",
        "shopper=abc",
        "from=yesterday",
        "to=2026-13-01",
        "sort=RANDOM",
        "page=0",
        "page=10001",
        "page=abc",
        "size=0",
        "size=101"
      })
  void whatTheApiRefuses(String query) {
    Answer answer = admin.browser().get(ORDERS + "?" + query);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
  }

  @ParameterizedTest
  @ValueSource(strings = {"page=10000", "size=100", "sort=NEWEST", "sort=OLDEST", "from=1999-12-31", "to=9999-12-31"})
  void whatTheApiTakes(String query) {
    assertThat(list(query).required("items")).isNotNull();
  }

  /** A part of a number has at most 20 letters, which is more than any number has. */
  @Test
  void aNumberOfMoreThanTwentyLetters() {
    assertThat(list("number=" + "9".repeat(20)).required("items")).isEmpty();
    Answer longer = admin.browser().get(ORDERS + "?number=" + "9".repeat(21));
    assertThat(longer.status()).as(longer.body()).isEqualTo(400);
    assertThat(longer.code()).isEqualTo("validation_failed");
  }

  /** L11 and L12: pages of 50 by default, and one query for a page whatever it holds. */
  @Test
  void pagesOfFiftyWithOneQueryEach() {
    LocalDate day = ownDay();
    Person a = people.shopper(port);
    for (int i = 0; i < 51; i++) {
      walk.placedAt(false, idOf(a), noonOf(day).plusSeconds(i), UUID.randomUUID());
    }

    JsonNode first = list(onlyOn(day));
    assertThat(first.required("items")).hasSize(50);
    assertThat(first.required("totalPages").asInt()).isEqualTo(2);
    assertThat(list(onlyOn(day) + "&page=2").required("items")).hasSize(1);

    String every =
        onlyOn(day) + "&number=2&status=PENDING_PAYMENT&paymentMethod=ONLINE&paymentStatus=AWAITING&shopper=" + a.id();
    for (String query : List.of(onlyOn(day) + "&size=5", onlyOn(day), every, every + "&sort=OLDEST&size=5", "")) {
      assertThat(statements.causedBy(() -> list(query), "orders")).as(query).isEqualTo(1);
      assertThat(statements.causedBy(() -> list(query), ANY_OTHER)).as(query).isZero();
    }
  }

  /** D1: the page of one order holds everything to pack it, with exactly the fields of the design. */
  @Test
  void theOrderHoldsEverythingToPackIt(CapturedOutput output) {
    Person shopper = people.shopper(port);
    Placed order = walk.placedAt(idOf(shopper), noonOf(ownDay()), 1, true, true);

    JsonNode read = read(order.number());

    assertThat(read.propertyNames())
        .containsExactly(
            "number",
            "placedAt",
            "status",
            "paymentMethod",
            "paymentStatus",
            "shopperId",
            "lines",
            "units",
            "goodsPaise",
            "couponCode",
            "discountPaise",
            "deliveryFeePaise",
            "cashFeePaise",
            "totalPaise",
            "supply",
            "cgstPaise",
            "sgstPaise",
            "igstPaise",
            "deliverTo",
            "fewestDays",
            "mostDays",
            "history",
            "payments",
            "refunds",
            "allowedMoves",
            "refundIfCancelledPaise",
            "invoiceNumber",
            "shipRequest",
            "shipment",
            "mayRecordCash",
            "cashCollection",
            "refundIfSentBackPaise",
            "sentBack",
            "creditNoteNumber",
            "returnLastDay",
            "returnWindowOpen",
            "returnAsked",
            "refundIfReturnedPaise",
            "returned",
            "mayRecordPayback",
            "cashPayback",
            "replacementShipRequest",
            "replacementShipment",
            "challanNumber",
            "consignment",
            "trackingCorrections",
            "correctableParcel",
            "deliveryDays");
    assertThat(read.required("shipRequest").isNull()).as("not packed yet").isTrue();
    assertThat(read.required("deliveryDays").isNull()).as("not shipped yet, so not delivered, of #455").isTrue();
    assertThat(read.required("trackingCorrections")).as("never left, of #453").isEmpty();
    assertThat(read.required("correctableParcel").isNull()).as("no parcel on its way, of #453").isTrue();
    assertThat(read.required("consignment").isNull()).as("not packed yet, so nothing may be shipped, of #431").isTrue();
    assertThat(read.required("returnLastDay").isNull()).as("not delivered yet, of #151").isTrue();
    assertThat(read.required("returnWindowOpen").asBoolean()).isFalse();
    assertThat(read.required("returnAsked").isNull()).isTrue();
    assertThat(read.required("shipment").isNull()).isTrue();
    assertThat(read.required("mayRecordCash").asBoolean()).as("not delivered yet").isFalse();
    assertThat(read.required("cashCollection").isNull()).isTrue();
    assertThat(read.required("refundIfSentBackPaise").isNull()).as("not shipped yet, X2 of #152").isTrue();
    assertThat(read.required("sentBack").isNull()).isTrue();
    assertThat(read.required("creditNoteNumber").isNull()).isTrue();
    assertThat(read.required("refundIfReturnedPaise").isNull()).as("no return asked for, X2 of #401").isTrue();
    assertThat(read.required("returned").isNull()).isTrue();
    assertThat(read.required("mayRecordPayback").asBoolean()).as("not returned, X2 of #402").isFalse();
    assertThat(read.required("cashPayback").isNull()).isTrue();
    assertThat(read.required("replacementShipRequest").isNull()).as("no replacement, of #435").isTrue();
    assertThat(read.required("replacementShipment").isNull()).isTrue();
    assertThat(read.required("challanNumber").isNull()).isTrue();
    assertThat(read.required("payments")).as("an order in cash").isEmpty();
    assertThat(read.required("refunds")).as("an order in cash").isEmpty();
    Map<String, Object> row = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", order.id().value());
    assertThat(read.required("number").asString()).isEqualTo(order.number());
    assertThat(read.required("shopperId").asString()).isEqualTo(shopper.id().toString());
    assertThat(read.required("status").asString()).isEqualTo("CONFIRMED");
    assertThat(read.required("paymentMethod").asString()).isEqualTo("CASH_ON_DELIVERY");
    assertThat(read.required("paymentStatus").asString()).isEqualTo("COD_PENDING");
    assertThat(read.required("couponCode").asString()).isEqualTo("DIWALI10").isEqualTo(row.get("coupon_code"));
    assertThat(read.required("goodsPaise").asLong()).isEqualTo(2_999_900L).isEqualTo(row.get("goods_paise"));
    assertThat(read.required("discountPaise").asLong()).isEqualTo(500_000L).isEqualTo(row.get("discount_paise"));
    assertThat(read.required("deliveryFeePaise").asLong()).isZero();
    assertThat(read.required("cashFeePaise").asLong()).isEqualTo(4_900L).isEqualTo(row.get("cash_fee_paise"));
    assertThat(read.required("totalPaise").asLong()).isEqualTo(2_504_800L).isEqualTo(row.get("total_paise"));
    assertThat(read.required("supply").asString()).isEqualTo("WITHIN_STATE");
    assertThat(read.required("cgstPaise").asLong()).isEqualTo(191_045L).isEqualTo(row.get("cgst_paise"));
    assertThat(read.required("sgstPaise").asLong()).isEqualTo(191_043L).isEqualTo(row.get("sgst_paise"));
    assertThat(read.required("igstPaise").asLong()).isZero();
    assertThat(read.required("units").asInt()).isEqualTo(1);
    assertThat(read.required("fewestDays").asInt()).isEqualTo(2);
    assertThat(read.required("mostDays").asInt()).isEqualTo(4);
    JsonNode line = read.required("lines").get(0);
    assertThat(read.required("lines")).hasSize(1);
    assertThat(line.propertyNames())
        .containsExactly("name", "brand", "choices", "picture", "quantity", "unitPricePaise", "amountPaise");
    assertThat(JSON.writeValueAsString(line))
        .isEqualTo(
            "{\"name\":\"Galaxy A56 1\",\"brand\":\"Samsung\",\"choices\":\"Black\",\"picture\":null,\"quantity\":1,"
                + "\"unitPricePaise\":2999900,\"amountPaise\":2999900}");
    assertThat(JSON.writeValueAsString(read.required("deliverTo")))
        .isEqualTo(
            "{\"name\":\"Priya Sharma\",\"phone\":\"9876543210\",\"line1\":\"Flat 4B, Lotus Apartments\","
                + "\"line2\":\"Gomti Nagar\",\"landmark\":\"Near the park\",\"city\":\"Lucknow\","
                + "\"state\":\"UTTAR_PRADESH\",\"pincode\":\"226010\",\"district\":\"Lucknow\"}");
    JsonNode step = read.required("history").get(0);
    assertThat(read.required("history")).hasSize(1);
    assertThat(step.propertyNames())
        .containsExactly("from", "to", "by", "byId", "note", "reason", "at", "deliveredOn");
    assertThat(step.required("reason").isNull()).isTrue();
    assertThat(step.required("deliveredOn").isNull()).as("only a delivery has a day, #455").isTrue();
    // #153: an admin may pack or cancel a confirmed order, and a cancel of one in cash gives nothing back.
    assertThat(read.required("allowedMoves").valueStream().map(JsonNode::asString)).containsExactly("PACKED", "CANCELLED");
    assertThat(read.required("refundIfCancelledPaise").asLong()).isZero();
    assertThat(step.required("from").isNull()).isTrue();
    assertThat(step.required("to").asString()).isEqualTo("CONFIRMED");
    assertThat(step.required("by").asString()).isEqualTo("SHOPPER");
    assertThat(step.required("byId").asString()).isEqualTo(shopper.id().toString());
    assertThat(step.required("note").isNull()).isTrue();
    assertThat(Instant.parse(step.required("at").asString())).isEqualTo(((Timestamp) row.get("placed_at")).toInstant());
    assertThat(JSON.writeValueAsString(read))
        .as("nothing that only the shop's machinery needs")
        .doesNotContain(row.get("reservation_id").toString(), order.id().value().toString(), "@example.com");

    // A3: neither the read nor a search writes whom the parcel goes to into the logs.
    list("number=" + encoded(order.number()));
    Logs.assertNeverMention(output.getAll(), "Priya Sharma", "9876543210", "Lotus Apartments", "Gomti Nagar");
  }

  /** D2: every move says who made it, with its note: the shopper, the shop, then an admin twice. */
  @Test
  void everyMoveSaysWhoMadeIt() {
    UserId shopper = idOf(people.shopper(port));
    Placed order = walk.at(OrderStatus.SHIPPED, false, shopper, idOf(admin));

    JsonNode read = read(order.number());

    assertThat(
            read.required("history").valueStream()
                .map(
                    step ->
                        String.join(
                            " ",
                            step.required("from").isNull() ? "-" : step.required("from").asString(),
                            step.required("to").asString(),
                            step.required("by").asString(),
                            step.required("byId").isNull() ? "-" : step.required("byId").asString(),
                            step.required("note").isNull() ? "-" : step.required("note").asString()))
                .toList())
        .containsExactly(
            "- PENDING_PAYMENT SHOPPER " + shopper.value() + " -",
            "PENDING_PAYMENT CONFIRMED SYSTEM - " + OrderWalk.NOTE,
            "CONFIRMED PACKED ADMIN " + admin.id() + " " + OrderWalk.NOTE,
            "PACKED SHIPPED ADMIN " + admin.id() + " " + OrderWalk.NOTE);
    List<Instant> times =
        database
            .queryForList(
                "SELECT at FROM orders.order_status_history WHERE order_id = ? ORDER BY at, id",
                Timestamp.class,
                order.id().value())
            .stream()
            .map(Timestamp::toInstant)
            .toList();
    assertThat(read.required("history").valueStream().map(step -> Instant.parse(step.required("at").asString())))
        .containsExactlyElementsOf(times);
    assertThat(read.required("status").asString()).isEqualTo("SHIPPED");
    assertThat(read.required("paymentStatus").asString()).isEqualTo(paymentStatusOf(order));
  }

  /** A6 of #139: every attempt to pay this order, with what Razorpay calls it and what was wrong, and no other order's. */
  @Test
  void theAttemptsToPayStandOnTheOrder() {
    Paying paying = new Paying(shop, people, port);
    Person shopper = people.shopper(port);
    Placed order = paying.waiting(shopper);
    Placed other = paying.waiting(shopper);
    String first = paying.begin(shopper, order);
    String second = paying.begin(shopper, order);
    paying.begin(shopper, other);
    var wrong = Paying.paid(first, Map.of("outcome", "captured", "amount", 100));
    var right = Paying.paid(second);
    Paying.check(shopper, order, wrong);
    Paying.assertPaid(Paying.check(shopper, order, right));

    JsonNode payments = read(order.number()).required("payments");

    assertThat(payments).hasSize(2);
    JsonNode mismatched = payments.get(0);
    assertThat(mismatched.propertyNames())
        .containsExactly(
            "attempt",
            "status",
            "amountPaise",
            "startedAt",
            "razorpayOrderId",
            "razorpayPaymentId",
            "capturedAt",
            "mismatch");
    assertThat(mismatched.required("attempt").asInt()).isEqualTo(1);
    assertThat(mismatched.required("status").asString()).isEqualTo("MISMATCHED");
    assertThat(mismatched.required("amountPaise").asLong()).isEqualTo(Paying.TOTAL);
    assertThat(mismatched.required("razorpayOrderId").asString()).isEqualTo(first);
    assertThat(mismatched.required("razorpayPaymentId").asString()).isEqualTo(wrong.payment());
    assertThat(mismatched.required("capturedAt").isNull()).isTrue();
    assertThat(mismatched.required("mismatch").propertyNames())
        .containsExactly("kind", "takenPaise", "currency", "at");
    assertThat(mismatched.required("mismatch").required("kind").asString()).isEqualTo("AMOUNT");
    assertThat(mismatched.required("mismatch").required("takenPaise").asLong()).isEqualTo(100);
    assertThat(mismatched.required("mismatch").required("currency").asString()).isEqualTo("INR");
    JsonNode captured = payments.get(1);
    assertThat(captured.required("attempt").asInt()).isEqualTo(2);
    assertThat(captured.required("status").asString()).isEqualTo("CAPTURED");
    assertThat(captured.required("razorpayOrderId").asString()).isEqualTo(second);
    assertThat(captured.required("razorpayPaymentId").asString()).isEqualTo(right.payment());
    assertThat(Instant.parse(captured.required("capturedAt").asString()))
        .isEqualTo(((Timestamp) paying.attemptOf(order, 2).get("captured_at")).toInstant());
    assertThat(captured.required("mismatch").isNull()).isTrue();
  }

  /** D3: an order without a coupon. */
  @Test
  void anOrderWithoutACoupon() {
    Placed order = walk.placed(false, idOf(people.shopper(port)));

    JsonNode read = read(order.number());

    assertThat(read.required("couponCode").isNull()).isTrue();
    assertThat(read.required("discountPaise").asLong()).isZero();
    assertThat(read.required("cashFeePaise").asLong()).isZero();
    assertThat(read.required("deliverTo").required("line2").isNull()).isTrue();
    assertThat(read.required("deliverTo").required("landmark").isNull()).isTrue();
  }

  /** D4: a number that no order has. */
  @ParameterizedTest
  @ValueSource(strings = {"ZZ9999-99999999", "not-a-number", "PK2612-"})
  void aNumberThatNoOrderHas(String number) {
    Answer answer = admin.browser().get(ORDERS + "/" + number);

    assertThat(answer.status()).as(answer.body()).isEqualTo(404);
    assertThat(answer.code()).isEqualTo("order_not_found");
  }

  /**
   * D5: four queries for an order, however many lines and moves it has: three for the order and one for how its
   * shipping began (#149). A fifth for one that an admin may cancel (#153), or record as come back (#152), which asks
   * what went back as paid twice. Shipping is asked for the parcel only once shipping began.
   */
  @Test
  void threeQueriesForAnOrder() {
    Placed small = walk.placed(true, idOf(people.shopper(port)));
    Placed walked = walk.at(OrderStatus.SHIPPED, false, idOf(people.shopper(port)), idOf(admin));
    Placed large = walk.placedAt(idOf(people.shopper(port)), noonOf(ownDay()), 3, false, false);

    for (Placed order : List.of(small, walked, large)) {
      boolean mayRefund =
          read(order.number())
              .required("allowedMoves")
              .valueStream()
              .anyMatch(to -> to.asString().equals("CANCELLED") || to.asString().equals("RTO"));
      assertThat(statements.causedBy(() -> read(order.number()), "orders"))
          .as(order.number())
          .isEqualTo(mayRefund ? 5 : 4);
      assertThat(statements.causedBy(() -> read(order.number()), ANY_OTHER))
          .isEqualTo(order == walked ? 1 : 0);
    }
    assertThat(read(small.number()).required("refundIfCancelledPaise").asLong()).isZero();
    assertThat(read(walked.number()).required("refundIfCancelledPaise").isNull()).as("a shipped order").isTrue();
    assertThat(read(walked.number()).required("allowedMoves").valueStream().map(JsonNode::asString))
        .containsExactly("DELIVERED", "RTO");
    // Shipped by the walk, which writes a ship request and no parcel: nothing to correct, or the correction would be
    // written and then find no parcel in shipping (#453).
    assertThat(read(walked.number()).required("correctableParcel").isNull()).as("shipped without a parcel").isTrue();
    assertThat(read(large.number()).required("lines").valueStream().map(line -> line.required("name").asString()))
        .containsExactly("Galaxy A56 1", "Galaxy A56 2", "Galaxy A56 3");
    assertThat(read(walked.number()).required("history")).hasSize(4);
  }

  /** D6: an admin reads the order of any shopper, which is the point, and the list finds it. */
  @Test
  void anAdminReadsTheOrderOfAnyShopper() {
    Person shopper = people.shopper(port);
    Placed order = walk.placed(false, idOf(shopper));

    assertThat(read(order.number()).required("shopperId").asString()).isEqualTo(shopper.id().toString());
    assertThat(people.admin(port).browser().get(ORDERS + "/" + order.number()).status()).isEqualTo(200);
    Answer asTheShopper = shopper.browser().get(ORDERS + "/" + order.number());
    assertThat(asTheShopper.status()).isEqualTo(403);
    assertThat(asTheShopper.body()).doesNotContain(order.number(), "Priya");
  }

  /** A day of India that no other test of this class takes, with the nine after it. */
  private static LocalDate ownDay() {
    return LocalDate.of(2041, 1, 1).plusDays(10L * NEXT_DAY.getAndIncrement());
  }

  private static Instant noonOf(LocalDate day) {
    return day.atTime(LocalTime.NOON).atZone(INDIA).toInstant();
  }

  private static String onlyOn(LocalDate day) {
    return "from=" + day + "&to=" + day;
  }

  private static UserId idOf(Person person) {
    return new UserId(person.id());
  }

  private String paymentStatusOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }

  private JsonNode list(String query) {
    Answer answer = admin.browser().get(query.isEmpty() ? ORDERS : ORDERS + "?" + query);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The numbers of the first page, as asked. */
  private List<String> found(String query) {
    return numbersIn(list(query));
  }

  private JsonNode read(String number) {
    Browser browser = admin.browser();
    Answer answer = browser.get(ORDERS + "/" + number);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<String> numbersIn(JsonNode list) {
    return list.required("items").valueStream().map(item -> item.required("number").asString()).toList();
  }

  private static String encoded(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
