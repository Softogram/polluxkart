package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.stockOf;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;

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
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Many shoppers, and many requests of one shopper, at the same moment, over HTTP. Every race starts behind one gate,
 * runs several rounds with fresh stock, and checks that both outcomes happened, so that "nothing happened" never reads
 * as "the limit held". The ids are those of the test plan.
 */
@IntegrationTest
class PlacementRacesTest {

  private static final int ROUNDS = 3;

  /** Pincodes that no other test uses: 330000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(330_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Store store;
  private String lucknow;

  /** A shopper with one unit of a version in the cart and an address, and the total of their quote. */
  private record Buyer(Person person, String address, long total) {}

  @BeforeEach
  void aShopThatDelivers() {
    Areas.asANewShopHasThem(database);
    store = new Store(people.admin(port).browser(), database);
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /** R1: fifty shoppers press at once for the last five units. */
  @Test
  void fiftyShoppersForTheLastFiveUnits() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      String sku = store.phone("Galaxy R" + round).get(0);
      store.receive(sku, 5);
      List<Buyer> buyers = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        buyers.add(buyer(sku));
      }

      List<Answer> answers =
          atOnce(
              50,
              i ->
                  () -> {
                    Buyer buyer = buyers.get(i);
                    return place(
                        buyer.person().browser(), UUID.randomUUID().toString(), buyer.address(), "ONLINE", buyer.total());
                  });

      assertThat(answers)
          .filteredOn(answer -> answer.status() == 201)
          .as("orders that got one of the last 5 units in round %d. More than 5 means that a shopper paid for a phone"
              + " the shop cannot send", round)
          .hasSize(5);
      assertThat(answers)
          .filteredOn(answer -> answer.status() != 201)
          .hasSize(45)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("not_enough_stock", "order_not_ready");
              });
      assertThat(stockOf(database, sku)).isEqualTo("5 on hand, 5 held");
      assertThat(liveUnitsOf(sku)).isEqualTo(5);
      assertThat(ordersWithoutTheirStock(sku)).isZero();
      assertThat(ordersOf(sku)).isEqualTo(5);
    }
  }

  /** R2: a shopper's page sends one attempt ten times at once: one order, held once, counted once. */
  @Test
  void tenRequestsOfOneAttemptAtOncePlaceOneOrder() throws Exception {
    String sku = store.phone("Galaxy R").get(0);
    store.receive(sku, 100);
    Person shopper = people.shopper(port);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
    for (int round = 0; round < 5; round++) {
      add(shopper.browser(), sku, 1);
      long total = totalOf(shopper.browser(), home, "ONLINE");
      String key = UUID.randomUUID().toString();

      List<Answer> answers = atOnce(10, i -> () -> place(shopper.browser(), key, home, "ONLINE", total));

      assertThat(answers)
          .as("round %d", round)
          .allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(201));
      assertThat(answers).extracting(Answer::body).containsOnly(answers.getFirst().body());
      assertThat(ordersOf(sku)).isEqualTo(round + 1);
      assertThat(stockOf(database, sku)).isEqualTo("100 on hand, " + (round + 1) + " held");
      assertThat(liveUnitsOf(sku)).isEqualTo(round + 1);
    }
  }

  /**
   * R4: after a refusal, the page's "Try again" is pressed ten times at once with the same key. The attempt's row is
   * held while a new run starts, so exactly one starts: one order, held once.
   */
  @Test
  void tenRepeatsOfARefusedAttemptAtOnceStartOneNewRun() throws Exception {
    Person shopper = people.shopper(port);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
    for (int round = 0; round < ROUNDS; round++) {
      String name = "Galaxy T" + round;
      String sku = store.phone(name).get(0);
      String product = store.productOf(sku, database);
      String code = name.toUpperCase(Locale.ROOT).replace(' ', '-') + "-BK";
      store.receive(sku, 10);
      add(shopper.browser(), sku, 1);
      long total = totalOf(shopper.browser(), home, "ONLINE");
      String key = UUID.randomUUID().toString();
      store.reprice(product, sku, code, 30_999_00, "Black");
      assertThat(place(shopper.browser(), key, home, "ONLINE", total).code()).isEqualTo("price_changed");
      store.reprice(product, sku, code, 29_999_00, "Black");

      List<Answer> answers = atOnce(10, i -> () -> place(shopper.browser(), key, home, "ONLINE", total));

      assertThat(answers)
          .as("round %d", round)
          .allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(201));
      assertThat(answers).extracting(Answer::body).containsOnly(answers.getFirst().body());
      assertThat(ordersOf(sku)).isEqualTo(1);
      assertThat(stockOf(database, sku)).isEqualTo("10 on hand, 1 held");
      assertThat(liveUnitsOf(sku)).isEqualTo(1);
    }
  }

  /** R3: the partner of R1, so that a refusal of every request could not pass it. */
  @Test
  void oneBuyerForOneUnitGetsIt() {
    String sku = store.phone("Galaxy R").get(0);
    store.receive(sku, 1);
    Buyer buyer = buyer(sku);

    Answer answer = place(buyer.person().browser(), UUID.randomUUID().toString(), buyer.address(), "ONLINE", buyer.total());

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    assertThat(stockOf(database, sku)).isEqualTo("1 on hand, 1 held");
    assertThat(ordersOf(sku)).isEqualTo(1);
  }

  // Helpers.

  private Buyer buyer(String sku) {
    Person person = people.shopper(port);
    Browser browser = person.browser();
    add(browser, sku, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    return new Buyer(person, home, totalOf(browser, home, "ONLINE"));
  }

  /** The units of the version that live reservations hold. */
  private int liveUnitsOf(String sku) {
    return database.queryForObject(
        """
        SELECT coalesce(sum(line.quantity), 0)::int FROM inventory.stock_reservation_lines line
          JOIN inventory.stock_reservations reservation ON reservation.id = line.reservation_id
         WHERE line.sku_id = ?::uuid AND reservation.status IN ('ACTIVE', 'COMMITTED')
        """,
        Integer.class,
        sku);
  }

  /**
   * Orders of the version whose reservation is not live and their own. Only this round's: other tests move the
   * sweeper's clock past the hold, which rightly frees the stock of every unpaid order before it.
   */
  private int ordersWithoutTheirStock(String sku) {
    return database.queryForObject(
        """
        SELECT count(*)::int FROM orders.orders o
          LEFT JOIN inventory.stock_reservations reservation
                 ON reservation.id = o.reservation_id AND reservation.order_id = o.id
                AND reservation.status IN ('ACTIVE', 'COMMITTED')
         WHERE reservation.id IS NULL
           AND o.id IN (SELECT order_id FROM orders.order_items WHERE sku_id = ?::uuid)
        """,
        Integer.class,
        sku);
  }

  private int ordersOf(String sku) {
    return database.queryForObject(
        "SELECT count(DISTINCT order_id)::int FROM orders.order_items WHERE sku_id = ?::uuid", Integer.class, sku);
  }

  /** Each call behind one gate, so that they really meet. */
  private static <T> List<T> atOnce(int count, IntFunction<Callable<T>> work) throws Exception {
    var gate = new CountDownLatch(1);
    var results = new ArrayList<T>();
    try (var threads = Executors.newFixedThreadPool(count)) {
      var running = new ArrayList<Future<T>>();
      for (int i = 0; i < count; i++) {
        Callable<T> one = work.apply(i);
        running.add(
            threads.submit(
                () -> {
                  gate.await();
                  return one.call();
                }));
      }
      gate.countDown();
      for (Future<T> result : running) {
        results.add(result.get());
      }
    }
    return results;
  }
}
