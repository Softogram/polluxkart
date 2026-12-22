package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.attemptsOf;
import static com.polluxkart.order.Checkout.everything;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.reservationsOf;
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

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private InventoryApi inventory;
  @Autowired private Reservations reservations;

  private String black;
  private Person shopper;
  private Browser browser;
  private String home;
  private long total;

  @BeforeEach
  void aShopperReadyToPlaceAnOrder() {
    everythingWorks();
    Areas.asANewShopHasThem(database);
    var store = new Store(people.admin(port).browser(), database);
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

  // Helpers.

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
    String fingerprint = new PlaceOrder(UUID.fromString(home), PaymentMethod.ONLINE, new Money(total)).fingerprint();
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
      };
    }
  }
}
