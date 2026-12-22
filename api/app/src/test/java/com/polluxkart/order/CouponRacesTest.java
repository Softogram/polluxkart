package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.quote;
import static com.polluxkart.promotion.Coupons.fixed;
import static com.polluxkart.promotion.Coupons.newCode;
import static com.polluxkart.promotion.Coupons.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.promotion.Coupons;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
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
 * Many shoppers at once for the last uses of a coupon, over HTTP, with plenty of stock, so that only the coupon's
 * limits decide. Each race starts behind one gate and runs several rounds with a new coupon, and checks that both
 * outcomes happened, so that "nobody got it" never reads as "the limit held". The ids are those of the test plan.
 */
@IntegrationTest
class CouponRacesTest {

  private static final int ROUNDS = 3;

  /** Pincodes that no other test uses: 360000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(360_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private com.polluxkart.Browser admin;
  private Store store;
  private String lucknow;

  /** A shopper with one phone in the cart and an address, and the total of their quote with the coupon. */
  private record Buyer(Person person, String address, long total) {}

  @BeforeEach
  void aShopThatDelivers() {
    Areas.asANewShopHasThem(database);
    admin = people.admin(port).browser();
    store = new Store(admin, database);
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        AREAS_ADMIN,
        Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true),
        AreaPlace.FIRST);
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /** P1: fifty shoppers press at once for the last five uses. Exactly five orders take it, and no more uses count. */
  @Test
  void fiftyShoppersForTheLastFiveUses() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      String sku = store.phone("Galaxy P" + round + " " + lucknow).get(0);
      store.receive(sku, 100);
      String code = newCode();
      String coupon = Coupons.add(admin, code, with(fixed(500_00), "totalLimit", 5));
      List<Buyer> buyers = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        buyers.add(buyer(sku, code));
      }

      List<Answer> answers =
          atOnce(
              50,
              i ->
                  () -> {
                    Buyer buyer = buyers.get(i);
                    return place(
                        buyer.person().browser(),
                        UUID.randomUUID().toString(),
                        buyer.address(),
                        "ONLINE",
                        buyer.total(),
                        code);
                  });

      assertThat(answers)
          .filteredOn(answer -> answer.status() == 201)
          .as(
              "orders that got one of the last 5 uses in round %d. More than 5 means that the shop gave away more"
                  + " than it meant to",
              round)
          .hasSize(5);
      assertThat(answers)
          .filteredOn(answer -> answer.status() != 201)
          .hasSize(45)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("coupon_refused", "order_not_ready");
              });
      assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isEqualTo(5);
      assertThat(liveUsesOf(coupon)).isEqualTo(5);
      assertThat(ordersWithTheCoupon(code)).isEqualTo(5);
      assertThat(ordersWithoutTheirUse(code)).isZero();
      assertThat(stockHeldOf(sku)).as("the losers hold no stock").isEqualTo(5);
    }
  }

  /** P2: one shopper sends ten attempts at once for a coupon of one use each: one order takes it. */
  @Test
  void tenAttemptsOfOneShopperAtOnceTakeOneUse() throws Exception {
    String sku = store.phone("Galaxy Q " + lucknow).get(0);
    store.receive(sku, 100);
    for (int round = 0; round < ROUNDS; round++) {
      // A shopper for each round: one may begin 10 attempts in 15 minutes.
      Person shopper = people.shopper(port);
      String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
      String code = newCode();
      String coupon = Coupons.add(admin, code, fixed(500_00));
      add(shopper.browser(), sku, 1);
      long total = quote(shopper.browser(), home, "ONLINE", code).required("totalPaise").asLong();

      List<Answer> answers =
          atOnce(10, i -> () -> place(shopper.browser(), UUID.randomUUID().toString(), home, "ONLINE", total, code));

      assertThat(answers).filteredOn(answer -> answer.status() == 201).as("round %d", round).hasSize(1);
      assertThat(answers)
          .filteredOn(answer -> answer.status() != 201)
          .hasSize(9)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("coupon_refused", "order_not_ready");
              });
      assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isEqualTo(1);
      assertThat(ordersWithTheCoupon(code)).isEqualTo(1);
    }
  }

  /** P3: the partner of P1, so that a refusal of every request could not pass it. */
  @Test
  void oneBuyerForTheLastUseGetsIt() {
    String sku = store.phone("Galaxy P " + lucknow).get(0);
    store.receive(sku, 1);
    String code = newCode();
    String coupon = Coupons.add(admin, code, with(fixed(500_00), "totalLimit", 1));
    Buyer buyer = buyer(sku, code);

    Answer answer =
        place(buyer.person().browser(), UUID.randomUUID().toString(), buyer.address(), "ONLINE", buyer.total(), code);

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isEqualTo(1);
    assertThat(Coupons.read(admin, coupon).required("standing").asString()).isEqualTo("USED_UP");
  }

  // Helpers.

  private Buyer buyer(String sku, String code) {
    Person person = people.shopper(port);
    add(person.browser(), sku, 1);
    String home = address(person.browser(), "UTTAR_PRADESH", lucknow);
    var quote = quote(person.browser(), home, "ONLINE", code);
    assertThat(quote.required("coupon").required("outcome").asString()).isEqualTo("APPLIES");
    return new Buyer(person, home, quote.required("totalPaise").asLong());
  }

  /** The uses of the coupon that count: held or used. */
  private int liveUsesOf(String coupon) {
    return database.queryForObject(
        "SELECT count(*)::int FROM promotion.coupon_redemptions WHERE coupon_id = ?::uuid AND status <> 'RELEASED'",
        Integer.class,
        coupon);
  }

  private int ordersWithTheCoupon(String code) {
    return database.queryForObject(
        "SELECT count(*)::int FROM orders.orders WHERE coupon_code = ?", Integer.class, code);
  }

  /** Orders that took the coupon and whose use is not theirs, or was given back. */
  private int ordersWithoutTheirUse(String code) {
    return database.queryForObject(
        """
        SELECT count(*)::int FROM orders.orders o
          LEFT JOIN promotion.coupon_redemptions use ON use.order_id = o.id AND use.status <> 'RELEASED'
         WHERE o.coupon_code = ? AND use.order_id IS NULL
        """,
        Integer.class,
        code);
  }

  private int stockHeldOf(String sku) {
    return database.queryForObject(
        "SELECT reserved FROM inventory.stock WHERE sku_id = ?::uuid", Integer.class, sku);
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
