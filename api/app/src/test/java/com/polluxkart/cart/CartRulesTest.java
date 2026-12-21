package com.polluxkart.cart;

import static com.polluxkart.cart.Store.CART;
import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.MovableClock;
import com.polluxkart.People;
import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Who may reach which cart, and how long a cart is kept. The clock of the whole program moves here. */
@IntegrationTest
@Import(CartRulesTest.Time.class)
class CartRulesTest {

  private static final MovableClock CLOCK = new MovableClock();
  private static final JsonMapper JSON = new JsonMapper();
  private static final String COOKIE = "__Host-pk_cart";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private List<Job> jobs;

  private Store store;
  private String black;
  private String blue;

  @BeforeEach
  void aPhoneInStock() {
    // A new hour for every test, so no limit carries over.
    CLOCK.advance(Duration.ofHours(2));
    store = new Store(people.admin(port).browser(), database);
    List<String> versions = store.phone("Galaxy A56");
    black = versions.get(0);
    blue = versions.get(1);
    store.receive(black, 20);
    store.receive(blue, 20);
  }

  /** No address names a cart, so the id of a version in another browser names that browser's own line. */
  @Test
  void aBrowserReachesOnlyItsOwnCart() {
    var priya = new Browser(port);
    priya.post(ITEMS, Map.of("sku", black, "quantity", 3));
    var rahul = new Browser(port);
    rahul.post(ITEMS, Map.of("sku", blue, "quantity", 1));

    Answer change = rahul.patch(ITEMS + "/" + black, Map.of("quantity", 9));
    Answer remove = rahul.delete(ITEMS + "/" + black);
    Answer read = rahul.get(CART);

    assertThat(change.status()).isEqualTo(404);
    assertThat(change.code()).isEqualTo("not_in_cart");
    assertThat(remove.body()).doesNotContain(black);
    assertThat(read.body()).doesNotContain(black).contains(blue);
    assertThat(priya.get(CART).body()).contains(black).doesNotContain(blue);
    assertThat(
            database.queryForObject(
                "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, black))
        .isEqualTo(3);
  }

  /** So nobody can put a token of their choice into somebody else's browser, and find the cart later. */
  @Test
  void aMadeUpTokenFindsNoCartAndIsNeverTaken() {
    String madeUp = "A".repeat(43);
    var stranger = new Browser(port).withCookie(COOKIE, madeUp);

    assertThat(JSON.readTree(stranger.get(CART).body()).required("lines")).isEmpty();
    Answer added = stranger.post(ITEMS, Map.of("sku", black, "quantity", 1));

    assertThat(added.status()).as(added.body()).isEqualTo(200);
    assertThat(stranger.cookie(COOKIE)).isNotEqualTo(madeUp).matches("[A-Za-z0-9_-]{43}");
    assertThat(new Browser(port).withCookie(COOKIE, madeUp).get(CART).body()).doesNotContain(black);
  }

  @Test
  void aChangeFromAnotherWebsiteIsRefused() {
    var guest = new Browser(port);
    guest.post(ITEMS, Map.of("sku", black, "quantity", 2));
    guest.withoutCsrfCookie();

    List<Answer> answers =
        List.of(
            guest.post(ITEMS, Map.of("sku", blue, "quantity", 1)),
            guest.patch(ITEMS + "/" + black, Map.of("quantity", 5)),
            guest.delete(ITEMS + "/" + black));

    assertThat(answers).extracting(Answer::status).containsOnly(403);
    assertThat(answers).extracting(Answer::code).containsOnly("csrf_invalid");
    assertThat(database.queryForObject("SELECT count(*) FROM cart.cart_items", Integer.class)).isEqualTo(1);
    assertThat(
            database.queryForObject(
                "SELECT quantity FROM cart.cart_items WHERE sku_id = ?::uuid", Integer.class, black))
        .isEqualTo(2);
  }

  @Test
  void aCartIsGoneThirtyDaysAfterItsLastChange() {
    var guest = new Browser(port);
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    String old = guest.cookie(COOKIE);

    CLOCK.advance(Duration.ofDays(30).minusSeconds(1));
    assertThat(guest.get(CART).body()).as("a second before").contains(black);
    CLOCK.advance(Duration.ofSeconds(1));
    assertThat(guest.get(CART).body()).as("at 30 days").doesNotContain(black);

    Answer added = guest.post(ITEMS, Map.of("sku", blue, "quantity", 1));
    assertThat(added.body()).contains(blue).doesNotContain(black);
    assertThat(guest.cookie(COOKIE)).as("a new cart").isNotEqualTo(old);
  }

  @Test
  void aChangeKeepsTheCartThirtyDaysMore() {
    var guest = new Browser(port);
    guest.post(ITEMS, Map.of("sku", black, "quantity", 1));
    CLOCK.advance(Duration.ofDays(29));
    guest.patch(ITEMS + "/" + black, Map.of("quantity", 2));

    CLOCK.advance(Duration.ofDays(29));

    assertThat(guest.get(CART).body()).contains(black);
  }

  @Test
  void theJobDeletesGuestCartsThatNobodyChangedForThirtyDays() {
    var old = new Browser(port);
    old.post(ITEMS, Map.of("sku", black, "quantity", 1));
    CLOCK.advance(Duration.ofDays(2));
    var newer = new Browser(port);
    newer.post(ITEMS, Map.of("sku", blue, "quantity", 1));
    CLOCK.advance(Duration.ofDays(29));
    Job cleanup =
        jobs.stream().filter(job -> job.name().equals("guest_cart_cleanup")).findFirst().orElseThrow();

    assertThat(cleanup.run()).isEqualTo(1);

    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts", Integer.class)).isEqualTo(1);
    assertThat(database.queryForObject("SELECT count(*) FROM cart.cart_items", Integer.class)).isEqualTo(1);
    assertThat(newer.get(CART).body()).contains(blue);
    assertThat(cleanup.run()).as("nothing more").isZero();
    assertThat(cleanup.every()).isEqualTo(Duration.ofHours(1));
  }

  /** So one computer cannot fill the database with empty carts. A browser that has a cart is never counted. */
  @Test
  void oneConnectionMakesAtMostAHundredCartsAnHour() {
    for (int cart = 0; cart < 100; cart++) {
      Answer answer = new Browser(port, "203.0.113.125").post(ITEMS, Map.of("sku", black, "quantity", 1));
      assertThat(answer.status()).as("cart " + cart + ": " + answer.body()).isEqualTo(200);
    }

    Answer refused = new Browser(port, "203.0.113.125").post(ITEMS, Map.of("sku", black, "quantity", 1));
    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isNotBlank();
    assertThat(new Browser(port, "203.0.113.126").post(ITEMS, Map.of("sku", black, "quantity", 1)).status())
        .as("another connection")
        .isEqualTo(200);
  }

  @Test
  void aBrowserWithACartIsNotCountedAgain() {
    var shopper = new Browser(port, "203.0.113.127");
    for (int press = 0; press < 150; press++) {
      Answer added = shopper.post(ITEMS, Map.of("sku", black, "quantity", 1));
      assertThat(added.status()).as("press " + press + ": " + added.body()).isEqualTo(200);
      assertThat(shopper.delete(ITEMS + "/" + black).status()).isEqualTo(200);
    }
    assertThat(database.queryForObject("SELECT count(*) FROM cart.carts", Integer.class)).isEqualTo(1);
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Time {

    @Bean
    @Primary
    Clock testClock() {
      return CLOCK;
    }
  }
}
