package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.attemptsOf;
import static com.polluxkart.order.Checkout.couponUseOf;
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
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.inventory.internal.Reservations;
import com.polluxkart.inventory.internal.Sweeper;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PlaceOrder;
import com.polluxkart.order.internal.persistence.Attempts;
import com.polluxkart.order.internal.persistence.BreakableOrderBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.OvertakenAttempts;
import com.polluxkart.promotion.Coupons;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.api.RedeemCoupon;
import com.polluxkart.promotion.api.Redemption;
import com.polluxkart.promotion.api.RedemptionOutcome;
import com.polluxkart.promotion.api.RedemptionStatus;
import com.polluxkart.promotion.internal.CouponSweeper;
import com.polluxkart.promotion.internal.persistence.Redemptions;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A crash between the order and inventory, which share no transaction. Test doubles make one step fail after the one
 * before it succeeded: the save of the order after the stock is held, the release after that, or the answer of the
 * reservation after inventory made it. A run that died is played by an attempt row that the test writes, as a crash
 * leaves it, and a run that comes first by one that the test starts right before another stops. Nothing may stay held
 * without an order for longer than the hold and the grace, and no order may exist without its stock. The ids are
 * those of the test plan.
 */
@IntegrationTest
@Import(PlacementFailuresTest.Doubles.class)
class PlacementFailuresTest {

  /** Pincodes that no other test uses: 340000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(340_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());
  private static final AtomicBoolean RELEASE_FAILS = new AtomicBoolean();
  private static final AtomicBoolean RESERVE_ANSWER_LOST = new AtomicBoolean();
  private static final AtomicBoolean COUPON_RELEASE_FAILS = new AtomicBoolean();
  private static final AtomicBoolean REDEEM_ANSWER_LOST = new AtomicBoolean();

  /** Runs right before inventory holds the stock, after the coupon's use is held. */
  private static final AtomicReference<Runnable> BEFORE_RESERVE = new AtomicReference<>();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private InventoryApi inventory;
  @Autowired private Reservations reservations;
  @Autowired private Redemptions redemptions;
  @Autowired private PromotionApi promotion;

  private String black;
  private Browser admin;
  private Person shopper;
  private Browser browser;
  private String home;
  private long total;

  @BeforeEach
  void aShopperReadyToPlaceAnOrder() {
    everythingWorks();
    Areas.asANewShopHasThem(database);
    admin = people.admin(port).browser();
    var store = new Store(admin, database);
    black = store.phone("Galaxy A56").get(0);
    store.receive(black, 20);
    String lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, false), AreaPlace.FIRST);
    shopper = people.shopper(port);
    browser = shopper.browser();
    add(browser, black, 2);
    home = address(browser, "UTTAR_PRADESH", lucknow);
    total = totalOf(browser, home, "ONLINE");
  }

  @AfterEach
  void everythingWorks() {
    BreakableOrderBook.SAVE_FAILS.set(false);
    BreakableOrderBook.NUMBER.set(null);
    OvertakenAttempts.BEFORE_A_STOP.set(null);
    RELEASE_FAILS.set(false);
    RESERVE_ANSWER_LOST.set(false);
    COUPON_RELEASE_FAILS.set(false);
    REDEEM_ANSWER_LOST.set(false);
    BEFORE_RESERVE.set(null);
    Areas.asANewShopHasThem(database);
  }

  /** C1: the stock is held, and the save fails. */
  @Test
  void aSaveThatFailsGivesTheStockBackAndLeavesNoOrder() {
    BreakableOrderBook.SAVE_FAILS.set(true);
    String key = UUID.randomUUID().toString();

    Answer failed = place(browser, key, home, "ONLINE", total);

    assertThat(failed.status()).as(failed.body()).isEqualTo(503);
    assertThat(failed.code()).isEqualTo("service_unavailable");
    assertThat(failed.body()).contains("\"requestId\"").doesNotContain("Exception", "orders went away");
    UUID run = runOf(key);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("STOPPED");
    assertThat(reservationsOf(database, run)).containsExactly("RELEASED");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 0 held");
    assertThat(database.queryForObject("SELECT count(*) FROM orders.orders WHERE id = ?", Integer.class, run)).isZero();
    assertThat(database.queryForObject("SELECT count(*) FROM orders.order_items WHERE order_id = ?", Integer.class, run))
        .isZero();
    assertThat(published(run)).isZero();
    assertThat(linesInTheCart()).as("the cart as it was").isEqualTo(1);
  }

  /**
   * C8 (#134): a save that another rule of the database refuses is a failure of the shop, never a refusal of cash on
   * delivery, which the database names otherwise. Here the save takes the number of the shopper's first order.
   */
  @Test
  void aSaveThatAnotherRuleRefusesIsNoRefusalOfCash() {
    JsonNode first = placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total));
    add(browser, black, 2);
    BreakableOrderBook.NUMBER.set(first.required("number").asString());

    Answer failed = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total);

    assertThat(failed.status()).as(failed.body()).isEqualTo(500);
    assertThat(failed.code()).isNotEqualTo("cod_not_available");
    assertThat(failed.body()).doesNotContain("orders_number_once", "Exception");
    assertThat(ordersOfTheShopper()).isEqualTo(1);
    assertThat(stockOf(database, black)).as("the failed placement gave its units back").isEqualTo("20 on hand, 2 held");
  }

  /** C2: the same attempt again once the save works places one order, as a new run. */
  @Test
  void theSameKeyAfterAFailedSavePlacesOneOrder() {
    BreakableOrderBook.SAVE_FAILS.set(true);
    String key = UUID.randomUUID().toString();
    assertThat(place(browser, key, home, "ONLINE", total).status()).isEqualTo(503);
    UUID first = runOf(key);
    BreakableOrderBook.SAVE_FAILS.set(false);

    JsonNode order = placed(place(browser, key, home, "ONLINE", total));

    UUID id = idOf(database, order.required("number").asString());
    assertThat(id).isNotEqualTo(first);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACED");
    assertThat(reservationsOf(database, id)).containsExactly("ACTIVE");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
  }

  /** C3: the save fails, and the release fails too: the sweeper gives the stock back after the hold and the grace. */
  @Test
  void stockThatCouldNotBeGivenBackIsSweptAfterTheHoldAndTheGrace() {
    BreakableOrderBook.SAVE_FAILS.set(true);
    RELEASE_FAILS.set(true);
    String key = UUID.randomUUID().toString();

    Answer failed = place(browser, key, home, "ONLINE", total);

    assertThat(failed.status()).as(failed.body()).isEqualTo(503);
    UUID run = runOf(key);
    assertThat(reservationsOf(database, run)).containsExactly("ACTIVE");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
    sweptAfter(Duration.ofMinutes(30 + 14));
    assertThat(reservationsOf(database, run)).as("not before the grace ends").containsExactly("ACTIVE");
    sweptAfter(Duration.ofMinutes(30 + 16));
    assertThat(reservationsOf(database, run)).containsExactly("RELEASED");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 0 held");
    assertThat(database.queryForObject("SELECT count(*) FROM orders.orders WHERE id = ?", Integer.class, run)).isZero();
  }

  /** C4: inventory holds the stock, and its answer is lost on the way. */
  @Test
  void aLostAnswerOfInventoryLeavesNoOrderAndTheSweeperFreesTheStock() {
    RESERVE_ANSWER_LOST.set(true);
    String key = UUID.randomUUID().toString();

    Answer failed = place(browser, key, home, "ONLINE", total);

    assertThat(failed.status()).as(failed.body()).isEqualTo(503);
    UUID run = runOf(key);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("STOPPED");
    assertThat(reservationsOf(database, run)).containsExactly("ACTIVE");
    assertThat(ordersOfTheShopper()).isZero();
    sweptAfter(Duration.ofMinutes(30 + 16));
    assertThat(reservationsOf(database, run)).containsExactly("RELEASED");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 0 held");
    RESERVE_ANSWER_LOST.set(false);

    JsonNode order = placed(place(browser, key, home, "ONLINE", total));

    UUID id = idOf(database, order.required("number").asString());
    assertThat(reservationsOf(database, id)).containsExactly("ACTIVE");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
    assertThat(ordersOfTheShopper()).isEqualTo(1);
  }

  /**
   * C5: a run died after inventory held its stock: its attempt has been placing for 2 minutes. The repeat takes it
   * over, with the same order and the same key, so inventory answers with the same reservation.
   */
  @Test
  void aRepeatTakesOverARunThatDiedAndHoldsTheStockOnce() {
    String key = UUID.randomUUID().toString();
    UUID order = UUID.randomUUID();
    UUID reservationKey = UUID.randomUUID();
    attemptPlacingSince(key, order, reservationKey, Duration.ofMinutes(2));
    Reservation held =
        inventory.reserve(
            new ReserveStock(
                reservationKey, new OrderId(order), List.of(new ReserveStock.Line(new SkuId(UUID.fromString(black)), 2)), 30));
    assertThat(held.outcome()).isEqualTo(ReservationOutcome.RESERVED);

    JsonNode placed = placed(place(browser, key, home, "ONLINE", total));

    assertThat(idOf(database, placed.required("number").asString())).isEqualTo(order);
    assertThat(
            database.queryForObject("SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order))
        .isEqualTo(held.id().value());
    assertThat(reservationsOf(database, order)).containsExactly("ACTIVE");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACED");
  }

  /** C6: a run that is still at work is waited for, and then the shopper is told so; nothing is written. */
  @Test
  void aRepeatWaitsForARunAtWorkAndThenSaysSo() {
    String key = UUID.randomUUID().toString();
    attemptPlacingSince(key, UUID.randomUUID(), UUID.randomUUID(), Duration.ZERO);
    var before = everything(database);
    long started = System.nanoTime();

    Answer waited = place(browser, key, home, "ONLINE", total);

    assertThat(Duration.ofNanos(System.nanoTime() - started)).isBetween(Duration.ofSeconds(9), Duration.ofSeconds(20));
    assertThat(waited.status()).as(waited.body()).isEqualTo(409);
    assertThat(waited.code()).isEqualTo("order_being_placed");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACING");
  }

  /**
   * C7: the save of a run fails, and before the run stops, a repeat takes it over and saves the order with the same
   * reservation. The stop then comes second: it gives back nothing, because the stock belongs to the saved order, and
   * answers with that order.
   */
  @Test
  void aStopThatComesSecondGivesBackNothing() {
    BreakableOrderBook.SAVE_FAILS.set(true);
    String key = UUID.randomUUID().toString();
    AtomicReference<Answer> repeat = new AtomicReference<>();
    OvertakenAttempts.BEFORE_A_STOP.set(
        () -> {
          // On a thread of its own, with a connection of its own: the stop's transaction holds nothing yet.
          Thread overtaking =
              Thread.ofPlatform()
                  .start(
                      () -> {
                        BreakableOrderBook.SAVE_FAILS.set(false);
                        // The run counts as dead, so the repeat takes it over.
                        database.update(
                            "UPDATE orders.attempts SET started_at = started_at - interval '2 minutes'"
                                + " WHERE user_id = ? AND idempotency_key = ?::uuid",
                            shopper.id(),
                            key);
                        repeat.set(place(browser, key, home, "ONLINE", total));
                      });
          try {
            overtaking.join(Duration.ofSeconds(30));
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });

    Answer first = place(browser, key, home, "ONLINE", total);

    JsonNode saved = placed(repeat.get());
    assertThat(placed(first)).as("the stop that came second answers with the saved order").isEqualTo(saved);
    UUID id = idOf(database, saved.required("number").asString());
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACED");
    assertThat(reservationsOf(database, id)).as("the saved order keeps its stock").containsExactly("ACTIVE");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
    assertThat(ordersOfTheShopper()).isEqualTo(1);
  }

  /** C8: the coupon's use is held, and the save fails: the use is given back, and the same attempt again takes it. */
  @Test
  void aSaveThatFailsGivesTheCouponsUseBack() {
    String code = lastUse();
    long withCoupon = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    BreakableOrderBook.SAVE_FAILS.set(true);
    String key = UUID.randomUUID().toString();

    assertThat(place(browser, key, home, "ONLINE", withCoupon, code).status()).isEqualTo(503);

    UUID run = runOf(key);
    assertThat(couponUseOf(database, run)).isEqualTo("RELEASED");
    assertThat(usesOf(code)).isZero();
    BreakableOrderBook.SAVE_FAILS.set(false);
    JsonNode order = placed(place(browser, key, home, "ONLINE", withCoupon, code));
    UUID id = idOf(database, order.required("number").asString());
    await().atMost(Duration.ofSeconds(10)).until(() -> "USED".equals(couponUseOf(database, id)));
    assertThat(usesOf(code)).isEqualTo(1);
  }

  /** C9: other shoppers take the stock after the coupon's use is held: the use is given back with the refusal. */
  @Test
  void stockThatRanOutAfterTheCouponGivesTheUseBack() {
    String code = lastUse();
    long withCoupon = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    BEFORE_RESERVE.set(() -> Store.hold(database, black, 19));
    String key = UUID.randomUUID().toString();

    Answer refused = place(browser, key, home, "ONLINE", withCoupon, code);

    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("not_enough_stock");
    assertThat(couponUseOf(database, runOf(key))).isEqualTo("RELEASED");
    assertThat(usesOf(code)).isZero();
  }

  /** C10: the save fails, and giving the use back fails too: the sweeper gives it back after the hold. */
  @Test
  void aUseThatCouldNotBeGivenBackIsSweptAfterTheHold() {
    String code = lastUse();
    long withCoupon = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    BreakableOrderBook.SAVE_FAILS.set(true);
    COUPON_RELEASE_FAILS.set(true);
    String key = UUID.randomUUID().toString();

    assertThat(place(browser, key, home, "ONLINE", withCoupon, code).status()).isEqualTo(503);

    UUID run = runOf(key);
    assertThat(couponUseOf(database, run)).isEqualTo("HELD");
    assertThat(reservationsOf(database, run)).as("the stock was given back").containsExactly("RELEASED");
    CouponSweeper.runLater(redemptions, Duration.ofMinutes(29));
    assertThat(couponUseOf(database, run)).as("not before the hold ends").isEqualTo("HELD");
    CouponSweeper.runLater(redemptions, Duration.ofMinutes(31));
    assertThat(couponUseOf(database, run)).isEqualTo("RELEASED");
    assertThat(usesOf(code)).isZero();
  }

  /**
   * C11: promotion holds the use, and its answer is lost on the way. The stop gives the use back by its order at once,
   * so the shopper's next try is not refused for the coupon that they never got.
   */
  @Test
  void aLostAnswerOfPromotionGivesTheUseBackAtOnce() {
    String code = lastUse();
    long withCoupon = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    REDEEM_ANSWER_LOST.set(true);
    String key = UUID.randomUUID().toString();

    assertThat(place(browser, key, home, "ONLINE", withCoupon, code).status()).isEqualTo(503);

    UUID run = runOf(key);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("STOPPED");
    assertThat(couponUseOf(database, run)).isEqualTo("RELEASED");
    assertThat(reservationsOf(database, run)).as("no stock was asked for").isEmpty();
    assertThat(usesOf(code)).isZero();
    REDEEM_ANSWER_LOST.set(false);
    JsonNode order = placed(place(browser, key, home, "ONLINE", withCoupon, code));
    assertThat(idOf(database, order.required("number").asString())).isNotEqualTo(run);
    assertThat(usesOf(code)).isEqualTo(1);
  }

  /** C12: a run died after promotion held its use. The repeat takes the run over, with the same order: one use. */
  @Test
  void aRepeatTakesOverARunThatDiedAndUsesTheCouponOnce() {
    String code = lastUse();
    JsonNode quote = quote(browser, home, "ONLINE", code);
    long withCoupon = quote.required("totalPaise").asLong();
    String key = UUID.randomUUID().toString();
    UUID order = UUID.randomUUID();
    attemptPlacingSince(key, order, UUID.randomUUID(), Duration.ofMinutes(2), withCoupon, code);
    assertThat(
            promotion.redeem(
                new RedeemCoupon(
                    new OrderId(order),
                    new UserId(shopper.id()),
                    code,
                    new Money(quote.required("goodsPaise").asLong()),
                    new Money(quote.required("discountPaise").asLong()))))
        .isEqualTo(Redemption.of(RedemptionOutcome.REDEEMED));

    JsonNode placed = placed(place(browser, key, home, "ONLINE", withCoupon, code));

    assertThat(idOf(database, placed.required("number").asString())).isEqualTo(order);
    await().atMost(Duration.ofSeconds(10)).until(() -> "USED".equals(couponUseOf(database, order)));
    assertThat(usesOf(code)).isEqualTo(1);
    assertThat(
            database.queryForObject(
                "SELECT count(*)::int FROM promotion.coupon_redemptions WHERE order_id = ?", Integer.class, order))
        .isEqualTo(1);
  }

  // Helpers.

  /** A new coupon of Rs 500 with one use left. Returns its code. */
  private String lastUse() {
    String code = Coupons.newCode();
    Coupons.add(admin, code, Coupons.with(Coupons.fixed(500_00), "totalLimit", 1));
    return code;
  }

  private int usesOf(String code) {
    return database.queryForObject("SELECT uses FROM promotion.coupons WHERE code = ?", Integer.class, code);
  }

  /** The order id of the attempt's current run. */
  private UUID runOf(String key) {
    return database.queryForObject(
        "SELECT order_id FROM orders.attempts WHERE user_id = ? AND idempotency_key = ?::uuid",
        UUID.class,
        shopper.id(),
        key);
  }

  /** An attempt as a run leaves it that began this long ago and never ended, by the shop's own clock. */
  private void attemptPlacingSince(String key, UUID order, UUID reservationKey, Duration ago) {
    attemptPlacingSince(key, order, reservationKey, ago, total, null);
  }

  private void attemptPlacingSince(
      String key, UUID order, UUID reservationKey, Duration ago, long expected, @Nullable String coupon) {
    String fingerprint =
        new PlaceOrder(UUID.fromString(home), PaymentMethod.ONLINE, new Money(expected), coupon).fingerprint();
    database.update(
        """
        INSERT INTO orders.attempts (user_id, idempotency_key, fingerprint, state, order_id, reservation_key, started_at)
        VALUES (?, ?::uuid, ?, 'PLACING', ?, ?, ?)
        """,
        shopper.id(),
        key,
        fingerprint,
        order,
        reservationKey,
        Timestamp.from(Instant.now().minus(ago)));
  }

  /** One run of the real sweeper, as if this much time had gone by since the reservation was made. */
  private void sweptAfter(Duration later) {
    Sweeper.runLater(reservations, later);
  }

  private int published(UUID order) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE serialized_event LIKE ?", Integer.class, "%" + order + "%");
  }

  private int ordersOfTheShopper() {
    return database.queryForObject("SELECT count(*) FROM orders.orders WHERE user_id = ?", Integer.class, shopper.id());
  }

  private int linesInTheCart() {
    return database.queryForObject(
        """
        SELECT count(*) FROM cart.cart_items item JOIN cart.carts cart ON cart.id = item.cart_id WHERE cart.user_id = ?
        """,
        Integer.class,
        shopper.id());
  }

  /** The real book and the real inventory, each behind a switch that a test can turn. */
  static class Doubles {

    @Bean
    @Primary
    OrderBook breakableOrderBook(JdbcClient database, JsonMapper json) {
      return new BreakableOrderBook(database, json);
    }

    @Bean
    @Primary
    Attempts overtakenAttempts(JdbcClient database) {
      return new OvertakenAttempts(database);
    }

    @Bean
    @Primary
    InventoryApi breakableInventory(@Qualifier("inventory") InventoryApi real) {
      return new InventoryApi() {
        @Override
        public DeliveryEstimate deliveryEstimate(Pincode pincode) {
          return real.deliveryEstimate(pincode);
        }

        @Override
        public List<Available> available(List<SkuId> skus) {
          return real.available(skus);
        }

        @Override
        public Reservation reserve(ReserveStock command) {
          Runnable before = BEFORE_RESERVE.get();
          if (before != null) {
            before.run();
          }
          Reservation made = real.reserve(command);
          if (RESERVE_ANSWER_LOST.get()) {
            throw new DataAccessResourceFailureException("the answer of inventory was lost on the way");
          }
          return made;
        }

        @Override
        public ReservationMove commit(ReservationId reservation) {
          return real.commit(reservation);
        }

        @Override
        public ReservationMove release(ReservationId reservation) {
          if (RELEASE_FAILS.get()) {
            throw new DataAccessResourceFailureException("the database of inventory does not answer");
          }
          return real.release(reservation);
        }

        @Override
        public ReservationMove consume(ReservationId reservation) {
          return real.consume(reservation);
        }

        @Override
        public ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units) {
          return real.sendBack(reservation, units);
        }

        @Override
        public ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units) {
          return real.takeBack(reservation, units);
        }
      };
    }

    @Bean
    @Primary
    PromotionApi breakablePromotion(@Qualifier("promotions") PromotionApi real) {
      return new PromotionApi() {
        @Override
        public CouponCheck check(UserId shopper, String typed, @Nullable OrderId placing) {
          return real.check(shopper, typed, placing);
        }

        @Override
        public Redemption redeem(RedeemCoupon command) {
          Redemption made = real.redeem(command);
          if (REDEEM_ANSWER_LOST.get()) {
            throw new DataAccessResourceFailureException("the answer of promotion was lost on the way");
          }
          return made;
        }

        @Override
        public RedemptionStatus use(OrderId order) {
          return real.use(order);
        }

        @Override
        public RedemptionStatus release(OrderId order) {
          if (COUPON_RELEASE_FAILS.get()) {
            throw new DataAccessResourceFailureException("the database of promotion does not answer");
          }
          return real.release(order);
        }
      };
    }
  }
}
