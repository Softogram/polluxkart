package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rules of cash on delivery that the database keeps (#134), whatever the program does: which orders count as open,
 * the most of open cash orders for each shopper when an order is saved, and the lock that makes two orders of one
 * shopper count one after the other. Orders here are written as {@code pk_app} by {@link OrderWalk}, and walked with
 * {@link OrderStates#move}. The ids are those of the test plan, docs/design/test/issue-134-cash-on-delivery.md.
 */
@IntegrationTest
class CashOrderRulesTest {

  private static final JsonMapper JSON = new JsonMapper();

  /** The black phone, Rs 29,999 at 18%. */
  private static final long PHONE = 29_999_00;

  /** Pincodes that no other test uses: 360000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(360_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private People people;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private OrderWalk walk;
  private final ExecutorService threads = Executors.newFixedThreadPool(2);

  @BeforeEach
  void walker() {
    asANewShopHasIt();
    walk = new OrderWalk(database, transactions, states);
  }

  @AfterEach
  void noThreadLeftBehind() {
    threads.shutdownNow();
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
    Areas.asANewShopHasThem(database);
  }

  /** H4: only an order paid in cash that is on its way counts, at every status of the table. */
  @Test
  void onlyConfirmedPackedAndShippedCashOrdersAreOpen() {
    var counted = new ArrayList<String>();
    for (OrderStatus status : OrderStatus.values()) {
      if (status != OrderStatus.PENDING_PAYMENT) {
        counted.add("cash " + status + " " + openOf(walk.at(status, true, newShopper(), ADMIN)));
      }
      counted.add("online " + status + " " + openOf(walk.at(status, false, newShopper(), ADMIN)));
    }

    assertThat(counted)
        .containsExactly(
            "online PENDING_PAYMENT 0",
            "cash CONFIRMED 1",
            "online CONFIRMED 0",
            "cash PACKED 1",
            "online PACKED 0",
            "cash SHIPPED 1",
            "online SHIPPED 0",
            "cash DELIVERED 0",
            "online DELIVERED 0",
            "cash RTO 0",
            "online RTO 0",
            "cash RETURN_REQUESTED 0",
            "online RETURN_REQUESTED 0",
            "cash RETURNED 0",
            "online RETURNED 0",
            // #403: its cash was collected, and the replacement's parcel brings no cash to collect.
            "cash REPLACEMENT_DUE 0",
            "online REPLACEMENT_DUE 0",
            // #435: nor on its way, nor once it was delivered.
            "cash REPLACEMENT_SHIPPED 0",
            "online REPLACEMENT_SHIPPED 0",
            "cash REPLACED 0",
            "online REPLACED 0",
            "cash CANCELLED 0",
            "online CANCELLED 0");
  }

  /** D1: written straight into the table, past the program, the third open cash order is still refused. */
  @Test
  void theDatabaseRefusesAnOrderInCashAboveTheMost() {
    UserId shopper = newShopper();
    walk.at(OrderStatus.DELIVERED, true, shopper, ADMIN);
    walk.placed(true, shopper);
    walk.placed(true, shopper);
    walk.placed(false, shopper);

    assertThatThrownBy(() -> walk.placed(true, shopper)).hasMessageContaining("orders_within_cash_limit");
    database.update("UPDATE orders.cash_rule SET open_orders_most = 3");
    walk.placed(true, shopper);
    assertThat(openOf(shopper)).isEqualTo(3);
    database.update("UPDATE orders.cash_rule SET open_orders_most = 1");
    assertThatThrownBy(() -> walk.placed(true, shopper)).hasMessageContaining("orders_within_cash_limit");
    assertThat(openOf(shopper)).as("a lower most refuses new orders, and keeps those on their way").isEqualTo(3);
    walk.placed(false, shopper);
  }

  /** D2: the table of locks belongs to the database's own rule: the shop cannot read it, change it or empty it. */
  @Test
  void theShopHasNoRightOnTheLocksOfShoppers() {
    walk.placed(true, newShopper());
    String rights =
        """
        SELECT count(*) FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('orders.cash_shoppers', right_name)
        """;

    assertThat(database.queryForObject(rights, Integer.class)).isZero();
    for (String statement :
        List.of(
            "SELECT count(*) FROM orders.cash_shoppers",
            "INSERT INTO orders.cash_shoppers VALUES (gen_random_uuid())",
            "UPDATE orders.cash_shoppers SET user_id = gen_random_uuid()",
            "DELETE FROM orders.cash_shoppers",
            "SELECT 1 FROM orders.cash_shoppers FOR UPDATE")) {
      assertThatThrownBy(() -> database.execute(statement)).as(statement).hasMessageContaining("permission denied");
    }
  }

  /** D5: the fee for cash is for cash only, its GST adds up to it, and the order's total holds it. */
  @Test
  void aFeeForCashIsOnlyForCashAndAddsUp() {
    assertThatThrownBy(() -> insert("ONLINE", "AWAITING", 4_900, 4_153, 374, 373))
        .hasMessageContaining("orders_cash_fee_only_for_cash");
    assertThatThrownBy(() -> insert("CASH_ON_DELIVERY", "COD_PENDING", 4_900, 4_153, 374, 374))
        .hasMessageContaining("orders_cash_fee_adds_up");
    assertThatThrownBy(() -> insert("CASH_ON_DELIVERY", "COD_PENDING", -1, -1, 0, 0))
        .hasMessageContaining("orders_cash_fee_range");
    // The total and its taxes leave the fee out, and still add up to each other.
    assertThatThrownBy(() -> insert("CASH_ON_DELIVERY", "COD_PENDING", 4_900, 4_153, 374, 373, false))
        .hasMessageContaining("orders_total_adds_up");
  }

  /**
   * K2: a cash order of the shopper that is not committed holds the shopper's lock. A placement of theirs in the
   * meantime waits for it, and then counts it.
   */
  @Test
  void aPlacementWaitsForTheShoppersLockAndThenCountsTheOrderThatHeldIt() throws Exception {
    Shop shop = shop();
    Person shopper = people.shopper(port);
    String home = address(shopper.browser(), shop.pincode());
    add(shopper.browser(), shop.sku());
    assertThat(place(shopper.browser(), home).status()).isEqualTo(201);
    add(shopper.browser(), shop.sku());
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);

    Future<Placed> holder =
        threads.submit(() -> walk.placedWhile(true, new UserId(shopper.id()), () -> waitFor(held, release)));
    assertThat(held.await(20, TimeUnit.SECONDS)).isTrue();
    Future<Answer> placing = threads.submit(() -> place(shopper.browser(), home));
    await().atMost(Duration.ofSeconds(20)).until(() -> placementsWaitingForALock() == 1);
    boolean doneWhileHeld = placing.isDone();
    release.countDown();
    holder.get(20, TimeUnit.SECONDS);
    Answer answer = placing.get(20, TimeUnit.SECONDS);

    assertThat(doneWhileHeld).isFalse();
    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("cod_not_available");
    assertThat(openOf(new UserId(shopper.id()))).isEqualTo(2);
    assertThat(stockOf(shop.sku())).as("the refused placement gave its unit back").isEqualTo("10 on hand, 1 held");
  }

  /** K3: the lock is the shopper's own, so another shopper's order in cash does not wait for it. */
  @Test
  void anotherShopperDoesNotWaitForTheLock() throws Exception {
    Shop shop = shop();
    Person other = people.shopper(port);
    String home = address(other.browser(), shop.pincode());
    add(other.browser(), shop.sku());
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    Future<Placed> holder = threads.submit(() -> walk.placedWhile(true, newShopper(), () -> waitFor(held, release)));
    assertThat(held.await(20, TimeUnit.SECONDS)).isTrue();

    Answer answer;
    try {
      answer = threads.submit(() -> place(other.browser(), home)).get(20, TimeUnit.SECONDS);
    } finally {
      release.countDown();
    }
    holder.get(20, TimeUnit.SECONDS);

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    assertThat(openOf(new UserId(other.id()))).isEqualTo(1);
  }

  // Helpers.

  private record Shop(String sku, String pincode) {}

  /** Ten black phones, and a pincode in Uttar Pradesh where cash is offered. */
  private Shop shop() {
    var store = new Store(people.admin(port).browser(), database);
    String sku = store.phone("Galaxy A56").get(0);
    store.receive(sku, 10);
    String lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
    return new Shop(sku, lucknow);
  }

  private static void waitFor(CountDownLatch held, CountDownLatch release) {
    held.countDown();
    try {
      if (!release.await(60, TimeUnit.SECONDS)) {
        throw new IllegalStateException("the test never released the lock");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** Placements of an order that wait for a lock, as the database's own list of its sessions says. */
  private int placementsWaitingForALock() {
    return database.queryForObject(
        """
        SELECT count(*)::int FROM pg_stat_activity
         WHERE pid <> pg_backend_pid() AND wait_event_type = 'Lock' AND query LIKE '%INSERT INTO orders.orders%'
        """,
        Integer.class);
  }

  private int openOf(Placed order) {
    return openOf(order.shopper());
  }

  private int openOf(UserId shopper) {
    return database.queryForObject("SELECT orders.open_cash_orders(?)", Integer.class, shopper.value());
  }

  private static UserId newShopper() {
    return new UserId(UUID.randomUUID());
  }

  /** An order row alone, with a fee for cash: a check of the row refuses it before its lines are missed. */
  private void insert(String method, String paymentStatus, long fee, long taxable, long cgst, long sgst) {
    insert(method, paymentStatus, fee, taxable, cgst, sgst, true);
  }

  /** @param feeInTheTotal false for a total and taxes of the goods alone, which leave the fee out */
  private void insert(
      String method, String paymentStatus, long fee, long taxable, long cgst, long sgst, boolean feeInTheTotal) {
    int in = feeInTheTotal ? 1 : 0;
    database.update(
        """
        INSERT INTO orders.orders (
            id, number, user_id, status, payment_method, payment_status, reservation_id, units,
            goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
            delivery_sgst_paise, delivery_igst_paise, cash_fee_paise, cash_fee_taxable_paise, cash_fee_cgst_paise,
            cash_fee_sgst_paise, cash_fee_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise,
            igst_paise, supply, place_of_supply, shop_state, deliver_to, phone, line1, city, state,
            pincode, district, fewest_days, most_days, placed_at)
        VALUES (gen_random_uuid(), 'PK2612-' || lpad(nextval('orders.order_numbers')::text, 5, '0'),
                gen_random_uuid(), ?, ?, ?, gen_random_uuid(), 1, 2999900, 0, 0, 0, 0, 0, 0, ?, ?, ?, ?, 0,
                2999900 + ?, 2542288 + ?, 228806 + ?, 228806 + ?, 0,
                'WITHIN_STATE', 'UTTAR_PRADESH', 'UTTAR_PRADESH', 'Priya Sharma', '9876543210',
                'Flat 4B, Lotus Apartments', 'Lucknow', 'UTTAR_PRADESH', '226001', 'Lucknow', 2, 4, now())
        """,
        method.equals("ONLINE") ? "PENDING_PAYMENT" : "CONFIRMED",
        method,
        paymentStatus,
        fee,
        taxable,
        cgst,
        sgst,
        fee * in,
        taxable * in,
        cgst * in,
        sgst * in);
  }

  private static void add(Browser shopper, String sku) {
    Answer answer = shopper.post(Store.ITEMS, Map.of("sku", sku, "quantity", 1));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  private static String address(Browser browser, String pincode) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", "Priya Sharma", "phone", "9876543210", "line1", "Flat 4B, Lotus Apartments"));
    form.putAll(Map.of("city", "Somewhere", "state", "UTTAR_PRADESH", "pincode", pincode));
    Answer answer = browser.post("/api/v1/me/addresses", form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  /** One phone in cash, as the page asks after a quote of Rs 29,999. */
  private static Answer place(Browser shopper, String address) {
    return shopper.postOnce(
        "/api/v1/orders",
        UUID.randomUUID().toString(),
        Map.of("addressId", address, "paymentMethod", "CASH_ON_DELIVERY", "expectedTotalPaise", PHONE));
  }

  private String stockOf(String sku) {
    return database.queryForObject(
        "SELECT on_hand || ' on hand, ' || reserved || ' held' FROM inventory.stock WHERE sku_id = ?::uuid",
        String.class,
        sku);
  }
}
