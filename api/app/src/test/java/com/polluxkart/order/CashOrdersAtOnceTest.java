package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.everything;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Orders in cash of one shopper placed at the same moment, over HTTP (#134). Every race starts behind one gate, runs
 * several rounds with a new shopper each, and checks that both outcomes happened, so that "nothing happened" never
 * reads as "the limit held". The ids are those of the test plan, docs/design/test/issue-134-cash-on-delivery.md.
 */
@IntegrationTest
class CashOrdersAtOnceTest {

  private static final int ROUNDS = 5;

  /** The black phone, Rs 29,999 at 18%. */
  private static final long PHONE = 29_999_00;

  /** Pincodes that no other test uses: 370000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(370_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Browser admin;
  private Store store;
  private String lucknow;

  @BeforeEach
  void aShopThatTakesCash() {
    asANewShopHasIt();
    admin = people.admin(port).browser();
    store = new Store(admin, database);
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        AREAS_ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
    Areas.asANewShopHasThem(database);
  }

  /**
   * K1: ten attempts in cash of one shopper at once, each with its own key, as from ten tabs. Each sees no open order
   * in its quote, so only the count when the order is saved can stop them. The first order empties the cart, so an
   * attempt that quotes after it may find nothing to order instead.
   */
  @Test
  void tenCashOrdersOfOneShopperAtOncePlaceExactlyTheMost() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      String sku = store.phone("Galaxy C" + round).get(0);
      store.receive(sku, 100);
      Person shopper = people.shopper(port);
      Browser browser = shopper.browser();
      add(browser, sku, 1);
      String home = address(browser, "UTTAR_PRADESH", lucknow);
      assertThat(totalOf(browser, home, "CASH_ON_DELIVERY")).isEqualTo(PHONE);

      List<Answer> answers =
          atOnce(10, () -> place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE));

      assertThat(answers)
          .filteredOn(answer -> answer.status() == 201)
          .as("orders in cash placed in round %d. More than 2 means one shopper owes the courier more than the rule"
              + " allows", round)
          .hasSize(2);
      List<Answer> refused = answers.stream().filter(answer -> answer.status() != 201).toList();
      assertThat(refused)
          .hasSize(8)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("cod_not_available", "order_not_ready");
              });
      assertThat(refused).extracting(Answer::code).as("round %d", round).contains("cod_not_available");
      assertThat(cashOrdersOf(shopper.id())).isEqualTo(2);
      assertThat(stockOf(database, sku)).as("only the 2 orders hold stock").isEqualTo("100 on hand, 2 held");
    }
  }

  /** K4: the rule counts when the order is saved, not when the shopper looked. */
  @Test
  void anAdminLowersTheMostBetweenTheQuoteAndTheOrder() {
    String sku = store.phone("Galaxy C").get(0);
    store.receive(sku, 10);
    Person shopper = people.shopper(port);
    Browser browser = shopper.browser();
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    add(browser, sku, 1);
    placed(place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", PHONE));
    add(browser, sku, 1);
    long total = totalOf(browser, home, "CASH_ON_DELIVERY");
    long version =
        Checkout.JSON.readTree(admin.get("/api/v1/admin/checkout/cash-on-delivery").body()).required("version").asLong();
    Answer lowered =
        admin.put(
            "/api/v1/admin/checkout/cash-on-delivery?version=" + version,
            Map.of("mostTotalPaise", 5_000_000, "openOrdersMost", 1, "feePaise", 0));
    assertThat(lowered.status()).as(lowered.body()).isEqualTo(204);
    var before = everything(database);

    Answer answer = place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", total);

    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("cod_not_available");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(stockOf(database, sku)).isEqualTo("10 on hand, 1 held");
  }

  // Helpers.

  private int cashOrdersOf(UUID shopper) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.orders WHERE user_id = ? AND payment_method = 'CASH_ON_DELIVERY'",
        Integer.class,
        shopper);
  }

  /** Each call behind one gate, so that they really meet. */
  private static <T> List<T> atOnce(int count, Callable<T> one) throws Exception {
    var gate = new CountDownLatch(1);
    var results = new ArrayList<T>();
    try (var threads = Executors.newFixedThreadPool(count)) {
      var running = new ArrayList<Future<T>>();
      for (int i = 0; i < count; i++) {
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
