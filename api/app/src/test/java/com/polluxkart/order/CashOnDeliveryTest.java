package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.attemptsOf;
import static com.polluxkart.order.Checkout.everything;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.quote;
import static com.polluxkart.order.Checkout.reservationsOf;
import static com.polluxkart.order.Checkout.stockOf;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import com.polluxkart.order.internal.DeliveryDays;
import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderStates;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.ShipRequestRows;
import com.polluxkart.order.internal.Transitions;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Cash on delivery at checkout (#134): what the quote tells about cash, and placing an order in cash, over HTTP as the
 * checkout page does it. The rule of cash is one row that the whole shop shares, so every test begins and ends with
 * it as a new shop has it. The ids are those of the test plan, docs/design/test/issue-134-cash-on-delivery.md.
 */
@IntegrationTest
class CashOnDeliveryTest {

  private static final String RULE = "/api/v1/admin/checkout/cash-on-delivery";

  /** The black phone, Rs 29,999 at 18%. */
  private static final long PHONE = 29_999_00;

  /** Pincodes that no other test uses: 350000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(350_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());
  private static final UserId MOVER = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private Statements statements;
  @Autowired private OrderStates states;

  private Browser admin;
  private Store store;
  private String black;
  private String blue;
  private Person shopper;
  private Browser browser;
  private String home;
  private String surat;

  @BeforeEach
  void aShopperInLucknowWhereCashIsOffered() {
    asANewShopHasIt();
    admin = people.admin(port).browser();
    store = new Store(admin, database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    store.receive(black, 50);
    shopper = people.shopper(port);
    browser = shopper.browser();
    int first = NEXT.getAndAdd(10);
    String lucknow = String.valueOf(first);
    String gujarat = String.valueOf(first + 1);
    directory.importDirectory(
        Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95", gujarat + ",SURAT,GUJARAT,21.17,72.83"));
    areas.add(
        AREAS_ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    areas.add(AREAS_ADMIN, Areas.inDays("Gujarat", Areas.states(IndianState.GUJARAT), 3, 6, false), AreaPlace.FIRST);
    home = address(browser, "UTTAR_PRADESH", lucknow);
    surat = address(browser, "GUJARAT", gujarat);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
    database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 0, free_from_paise = NULL");
    Areas.asANewShopHasThem(database);
  }

  /** H1: what a new shop tells about cash. */
  @Test
  void aNewShopTakesCashUpToFiftyThousandForTwoOrdersAtOnce() {
    add(browser, black, 1);

    JsonNode quote = quote(browser, home, "CASH_ON_DELIVERY");

    assertThat(quote.required("cash").toString())
        .isEqualTo("{\"refusals\":[],\"feePaise\":0,\"mostTotalPaise\":5000000,\"openOrdersMost\":2,\"openOrders\":0}");
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(PHONE);
    assertThat(quote.required("problems")).isEmpty();
  }

  /** H2 and P4: with two orders in cash on their way, the third is paid online. */
  @Test
  void aShopperWithTwoOpenCashOrdersPaysTheThirdOnline() {
    inCash();
    inCash();
    add(browser, black, 1);

    JsonNode cash = quote(browser, home, "CASH_ON_DELIVERY");
    JsonNode online = quote(browser, home, "ONLINE");
    Answer third = place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE);
    Answer paid = place(browser, UUID.randomUUID().toString(), home, "ONLINE", PHONE);

    assertThat(refusals(cash)).containsExactly("CASH_ORDERS_AT_LIMIT");
    assertThat(cash.required("cash").required("openOrders").asInt()).isEqualTo(2);
    assertThat(cash.required("problems")).extracting(JsonNode::asString).containsExactly("CASH_ORDERS_AT_LIMIT");
    assertThat(refusals(online)).containsExactly("CASH_ORDERS_AT_LIMIT");
    assertThat(online.required("problems")).isEmpty();
    assertThat(third.status()).as(third.body()).isEqualTo(409);
    assertThat(third.code()).isEqualTo("cod_not_available");
    assertThat(placed(paid).required("paymentMethod").asString()).isEqualTo("ONLINE");
    assertThat(cashOrdersOf(shopper.id())).isEqualTo(2);
  }

  /** H3: a delivered parcel, and a cancelled one, owe the courier nothing, so they no longer count. */
  @Test
  void aDeliveredOrACancelledOrderNoLongerCounts() {
    OrderId first = inCash();
    OrderId second = inCash();
    // One more phone, to ask the quotes below about.
    add(browser, black, 1);
    assertThat(refusals(quote(browser, home, "ONLINE"))).containsExactly("CASH_ORDERS_AT_LIMIT");

    move(first, OrderStatus.CONFIRMED, OrderStatus.PACKED, Mover.admin(MOVER));
    assertThat(refusals(quote(browser, home, "ONLINE"))).as("packed is still on its way").isNotEmpty();
    ShipRequestRows.ship(states, database, first, MOVER);
    assertThat(refusals(quote(browser, home, "ONLINE"))).as("shipped is still on its way").isNotEmpty();
    move(first, OrderStatus.SHIPPED, OrderStatus.DELIVERED, Mover.admin(MOVER));
    JsonNode afterTheDelivery = quote(browser, home, "ONLINE");
    // The phone in the cart, which empties it.
    placed(place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE));
    add(browser, black, 1);
    JsonNode atTheMostAgain = quote(browser, home, "ONLINE");
    move(second, OrderStatus.CONFIRMED, OrderStatus.CANCELLED, Mover.shopper(new UserId(shopper.id())));
    JsonNode afterTheCancel = quote(browser, home, "ONLINE");

    assertThat(refusals(afterTheDelivery)).isEmpty();
    assertThat(refusals(atTheMostAgain)).containsExactly("CASH_ORDERS_AT_LIMIT");
    assertThat(refusals(afterTheCancel)).isEmpty();
  }

  /** H5 and P5: the fee is in the total of a cash quote only, and the order keeps it with its GST. */
  @Test
  void aFeeForCashIsChargedOnlyInCashAndKeptInTheOrder() {
    rule(5_000_000, 2, 4_900);
    add(browser, black, 1);

    JsonNode cash = quote(browser, home, "CASH_ON_DELIVERY");
    JsonNode online = quote(browser, home, "ONLINE");
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE + 4_900));

    assertThat(cash.required("totalPaise").asLong()).isEqualTo(PHONE + 4_900);
    assertThat(cash.required("cash").required("feePaise").asLong()).isEqualTo(4_900);
    assertThat(online.required("totalPaise").asLong()).isEqualTo(PHONE);
    assertThat(online.required("cash").required("feePaise").asLong()).as("told for the choice").isEqualTo(4_900);
    assertThat(order.required("totalPaise").asLong()).isEqualTo(PHONE + 4_900);
    Map<String, Object> row =
        database.queryForMap(
            """
            SELECT cash_fee_paise, cash_fee_taxable_paise, cash_fee_cgst_paise, cash_fee_sgst_paise, cash_fee_igst_paise,
                   total_paise, goods_paise, taxable_paise + cgst_paise + sgst_paise + igst_paise AS parts
              FROM orders.orders WHERE id = ?
            """,
            idOf(database, order.required("number").asString()));
    // Rs 49 at 18% inside Uttar Pradesh, split as the delivery fee is (#132).
    assertThat(row.values())
        .extracting(value -> ((Number) value).longValue())
        .containsExactly(4_900L, 4_153L, 374L, 373L, 0L, PHONE + 4_900, PHONE, PHONE + 4_900);
    assertThat(cash.required("taxablePaise").asLong() + cash.required("cgstPaise").asLong()
            + cash.required("sgstPaise").asLong())
        .isEqualTo(PHONE + 4_900);
  }

  /** H6: the rule of cash and the shopper's count come in one query, beside the delivery fee's. */
  @Test
  void aQuoteAsksTheOrderServiceTwoQueries() {
    add(browser, black, 1);

    long queries =
        statements.causedBy(() -> assertThat(totalOf(browser, home, "CASH_ON_DELIVERY")).isEqualTo(PHONE), "orders");

    assertThat(queries).isEqualTo(2);
  }

  /** P1: the page's quote is not needed for the refusal: placing asks a fresh one. */
  @Test
  void cashWhereItIsNotOfferedIsRefusedWithoutAQuote() {
    add(browser, black, 1);
    var before = everything(database);

    Answer answer = place(browser, UUID.randomUUID().toString(), surat, "CASH_ON_DELIVERY", PHONE);

    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("cod_not_available");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("STOPPED");
  }

  /** P2 and P3: an order of exactly the highest total is taken in cash, and one of a paisa more is not. */
  @Test
  void exactlyTheHighestTotalIsTakenInCashAndAPaisaMoreIsNot() {
    add(browser, black, 1);
    rule(PHONE - 1, 2, 0);
    var before = everything(database);

    Answer above = place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE);
    var afterTheRefusal = everything(database);
    rule(PHONE, 2, 0);
    Answer at = place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE);

    assertThat(above.status()).as(above.body()).isEqualTo(409);
    assertThat(above.code()).isEqualTo("cod_not_available");
    assertThat(afterTheRefusal).isEqualTo(before);
    JsonNode order = placed(at);
    assertThat(order.required("status").asString()).isEqualTo("CONFIRMED");
    UUID id = idOf(database, order.required("number").asString());
    assertThat(database.queryForObject("SELECT payment_status FROM orders.orders WHERE id = ?", String.class, id))
        .isEqualTo("COD_PENDING");
    await().atMost(Duration.ofSeconds(20)).until(() -> reservationsOf(database, id).equals(List.of("COMMITTED")));
    assertThat(stockOf(database, black)).isEqualTo("50 on hand, 1 held");
  }

  /** P6: paying online is the one change the page offers at once, so its reason comes first. */
  @Test
  void theReasonOfCashComesBeforeALineOutOfStock() {
    store.receive(blue, 1);
    add(browser, black, 1);
    add(browser, blue, 1);
    // The last one goes to somebody else between the add and the press.
    Store.hold(database, blue, 1);
    var before = everything(database);

    Answer answer = place(browser, UUID.randomUUID().toString(), surat, "CASH_ON_DELIVERY", 2 * PHONE);

    assertThat(quote(browser, surat, "CASH_ON_DELIVERY").required("problems"))
        .extracting(JsonNode::asString)
        .containsExactly("LINES_TO_CHANGE", "CASH_NOT_OFFERED");
    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("cod_not_available");
    assertThat(everything(database)).isEqualTo(before);
  }

  /** P7: a lost answer of an order that reached the most is answered with that order, not refused. */
  @Test
  void theRepeatOfAPlacedCashOrderGetsItsOrderAtTheMost() {
    inCash();
    add(browser, black, 1);
    String key = UUID.randomUUID().toString();
    Answer second = place(browser, key, home, "CASH_ON_DELIVERY", PHONE);
    placed(second);
    awaitListeners();
    var after = everything(database);

    Answer again = place(browser, key, home, "CASH_ON_DELIVERY", PHONE);

    assertThat(again.status()).as(again.body()).isEqualTo(201);
    assertThat(again.body()).isEqualTo(second.body());
    assertThat(everything(database)).isEqualTo(after);
    assertThat(cashOrdersOf(shopper.id())).isEqualTo(2);
  }

  // Helpers.

  /** One black phone, ordered in cash to home. */
  private OrderId inCash() {
    add(browser, black, 1);
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE));
    return new OrderId(idOf(database, order.required("number").asString()));
  }

  /** The listeners of orders have done their work, such as committing the stock of a cash order. */
  private void awaitListeners() {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE listener_id LIKE 'order.%' AND status NOT IN ('COMPLETED', 'FAILED')
                    """,
                    Boolean.class));
  }

  /** A move by the shop's own code. A delivery is on today in India (#455). */
  private void move(OrderId order, OrderStatus from, OrderStatus to, Mover by) {
    LocalDate on = Transitions.delivers(from, to) ? DeliveryDays.dayOf(Instant.now()) : null;
    states.move(new Move(order, from, to, by, "Moved by a test of cash.", null, on, UUID.randomUUID()));
  }

  private void rule(long mostTotal, int openOrders, long fee) {
    Answer read = admin.get(RULE);
    assertThat(read.status()).as(read.body()).isEqualTo(200);
    long version = Checkout.JSON.readTree(read.body()).required("version").asLong();
    Answer changed =
        admin.put(
            RULE + "?version=" + version,
            Map.of("mostTotalPaise", mostTotal, "openOrdersMost", openOrders, "feePaise", fee));
    assertThat(changed.status()).as(changed.body()).isEqualTo(204);
  }

  private static List<String> refusals(JsonNode quote) {
    var names = new java.util.ArrayList<String>();
    for (JsonNode refusal : quote.required("cash").required("refusals")) {
      names.add(refusal.asString());
    }
    return names;
  }

  private int cashOrdersOf(UUID shopper) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.orders WHERE user_id = ? AND payment_method = 'CASH_ON_DELIVERY'",
        Integer.class,
        shopper);
  }
}
