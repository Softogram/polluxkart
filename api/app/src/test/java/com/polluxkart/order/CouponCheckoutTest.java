package com.polluxkart.order;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.couponUseOf;
import static com.polluxkart.order.Checkout.everything;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.quote;
import static com.polluxkart.promotion.Coupons.fixed;
import static com.polluxkart.promotion.Coupons.newCode;
import static com.polluxkart.promotion.Coupons.percent;
import static com.polluxkart.promotion.Coupons.today;
import static com.polluxkart.promotion.Coupons.with;
import static org.assertj.core.api.Assertions.assertThat;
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
import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderStates;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.promotion.Coupons;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * A shopper types a code at checkout: the quote says what it takes off or why it does not, and the order keeps what it
 * was placed with. Every amount comes from the server. The ids are those of the test plan.
 */
@IntegrationTest
class CouponCheckoutTest {

  /** Pincodes that no other test uses: 350000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(350_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());

  /** The black phone of the store: Rs 29,999. */
  private static final long PHONE = 29_999_00;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private OrderStates states;

  private Browser admin;
  private String black;
  private String lucknow;
  private Person shopper;
  private Browser browser;
  private String home;

  @BeforeEach
  void aShopperWithAPhoneInTheCart() {
    Areas.asANewShopHasThem(database);
    admin = people.admin(port).browser();
    var store = new Store(admin, database);
    black = store.phone("Galaxy C" + NEXT.get()).get(0);
    store.receive(black, 50);
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        AREAS_ADMIN,
        Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true),
        AreaPlace.FIRST);
    shopper = people.shopper(port);
    browser = shopper.browser();
    add(browser, black, 1);
    home = address(browser, "UTTAR_PRADESH", lucknow);
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /** K1: the share of a percent coupon, up to its maximum, comes off the goods; the order keeps it and its use. */
  @Test
  void aCouponComesOffTheQuoteAndTheOrderKeepsIt() {
    String code = newCode();
    String coupon = Coupons.add(admin, code, with(percent(10), "maximumDiscountPaise", 2_000_00));
    JsonNode without = quote(browser, home, "ONLINE");

    JsonNode quote = quote(browser, home, "ONLINE", " " + code.toLowerCase(java.util.Locale.ROOT) + " ");

    assertThat(quote.required("coupon").required("code").asString()).isEqualTo(code);
    assertThat(quote.required("coupon").required("outcome").asString()).isEqualTo("APPLIES");
    assertThat(quote.required("coupon").path("minimumOrderPaise").isNull()).isTrue();
    assertThat(quote.required("discountPaise").asLong())
        .as("10% is Rs 2,999.90, above the maximum")
        .isEqualTo(2_000_00);
    assertThat(quote.required("lines").path(0).required("discountPaise").asLong()).isEqualTo(2_000_00);
    assertThat(quote.required("totalPaise").asLong())
        .isEqualTo(without.required("totalPaise").asLong() - 2_000_00);
    assertThat(quote.required("problems")).isEmpty();

    long total = quote.required("totalPaise").asLong();
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total, code));

    UUID id = idOf(database, order.required("number").asString());
    assertThat(
            database.queryForMap(
                "SELECT coupon_code, discount_paise, total_paise FROM orders.orders WHERE id = ?", id))
        .containsEntry("coupon_code", code)
        .containsEntry("discount_paise", 2_000_00L)
        .containsEntry("total_paise", total);
    await().atMost(Duration.ofSeconds(10)).until(() -> "USED".equals(couponUseOf(database, id)));
    assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isEqualTo(1);
  }

  /** K2: a fixed amount, and the delivery fee is never part of what a coupon takes off. */
  @Test
  void aFixedCouponTakesItsAmountOffTheGoodsOnly() {
    String code = newCode();
    Coupons.add(admin, code, fixed(500_00));
    JsonNode without = quote(browser, home, "ONLINE");

    JsonNode quote = quote(browser, home, "ONLINE", code);

    assertThat(quote.required("discountPaise").asLong()).isEqualTo(500_00);
    assertThat(quote.required("goodsPaise").asLong()).isEqualTo(PHONE);
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(without.required("totalPaise").asLong() - 500_00);
  }

  /** K3: each reason, as the quote says it. The order cannot be placed with the code, and nothing is written. */
  @ParameterizedTest
  @ValueSource(strings = {"NOT_FOUND", "PAUSED", "NOT_STARTED", "EXPIRED", "USED_UP", "BELOW_MINIMUM"})
  void aCouponThatDoesNotWorkSaysWhyAndStopsTheOrder(String why) {
    String code = couponThatIs(why);
    var before = everything(database);

    JsonNode quote = quote(browser, home, "ONLINE", code);

    assertThat(quote.required("coupon").required("outcome").asString()).isEqualTo(why);
    assertThat(quote.required("discountPaise").asLong()).isZero();
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("COUPON_REFUSED");
    if (why.equals("BELOW_MINIMUM")) {
      assertThat(quote.required("coupon").required("minimumOrderPaise").asLong()).isEqualTo(PHONE + 1);
    } else {
      assertThat(quote.required("coupon").path("minimumOrderPaise").isNull()).isTrue();
    }
    Answer refused =
        place(browser, UUID.randomUUID().toString(), home, "ONLINE", quote.required("totalPaise").asLong(), code);
    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("order_not_ready");
    assertThat(everything(database)).isEqualTo(before);
  }

  /** K4: a shopper's second order is refused a coupon of one use for each shopper, and somebody else's is not. */
  @Test
  void aShopperWhoUsedACouponIsToldSo() {
    String code = newCode();
    Coupons.add(admin, code, fixed(500_00));
    long total = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total, code));
    add(browser, black, 1);

    assertThat(quote(browser, home, "ONLINE", code).required("coupon").required("outcome").asString())
        .isEqualTo("ALREADY_USED");
    Person other = people.shopper(port);
    add(other.browser(), black, 1);
    String theirs = address(other.browser(), "UTTAR_PRADESH", lucknow);
    assertThat(quote(other.browser(), theirs, "ONLINE", code).required("coupon").required("outcome").asString())
        .isEqualTo("APPLIES");
  }

  /** K5: without a code, or with an empty field, the quote has no coupon at all. */
  @Test
  void anEmptyFieldIsNoCoupon() {
    assertThat(quote(browser, home, "ONLINE").path("coupon").isNull()).isTrue();
    assertThat(quote(browser, home, "ONLINE", "").path("coupon").isNull()).isTrue();
    assertThat(quote(browser, home, "ONLINE", "   ").path("coupon").isNull()).isTrue();
    Answer tooLong =
        browser.post(
            Checkout.QUOTE, Map.of("addressId", home, "paymentMethod", "ONLINE", "couponCode", "A".repeat(41)));
    assertThat(tooLong.status()).isEqualTo(400);
    assertThat(tooLong.code()).isEqualTo("validation_failed");
  }

  /** K6: paused between the quote and the press. The order is not placed, and a fresh quote says why. */
  @Test
  void aCouponPausedAfterTheQuoteStopsTheOrder() {
    String code = newCode();
    String coupon = Coupons.add(admin, code, fixed(500_00));
    long total = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    Coupons.status(admin, coupon, "PAUSED");
    var before = everything(database);

    Answer refused = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total, code);

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("order_not_ready");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(quote(browser, home, "ONLINE", code).required("coupon").required("outcome").asString())
        .isEqualTo("PAUSED");
  }

  /** K7: an admin changed what it takes off since the quote: the total moved, so the shopper sees it first. */
  @Test
  void aCouponChangedAfterTheQuoteIsAChangedPrice() {
    String code = newCode();
    String coupon = Coupons.add(admin, code, fixed(500_00));
    long total = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    Coupons.change(admin, coupon, fixed(400_00));

    Answer refused = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total, code);

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("price_changed");
    assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isZero();
  }

  /** K8: the page sends the same attempt again: one order, one use. */
  @Test
  void theSameAttemptAgainPlacesOneOrderWithOneUse() {
    String code = newCode();
    String coupon = Coupons.add(admin, code, with(fixed(500_00), "totalLimit", 1));
    long total = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    String key = UUID.randomUUID().toString();

    Answer first = place(browser, key, home, "ONLINE", total, code);
    Answer again = place(browser, key, home, "ONLINE", total, code.toLowerCase(java.util.Locale.ROOT));

    assertThat(placed(again)).isEqualTo(placed(first));
    assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isEqualTo(1);
    assertThat(
            database.queryForObject(
                "SELECT count(*)::int FROM promotion.coupon_redemptions WHERE coupon_id = ?::uuid",
                Integer.class,
                coupon))
        .isEqualTo(1);
    Answer otherCoupon = place(browser, key, home, "ONLINE", total, newCode());
    assertThat(otherCoupon.status()).as("another body under the same key").isEqualTo(400);
    assertThat(otherCoupon.code()).isEqualTo("order_key_reused");
  }

  /** K9: a cancelled order gives its use back, so the coupon counts one use less and the shopper may use it again. */
  @Test
  void aCancelledOrderGivesItsUseBack() {
    String code = newCode();
    String coupon = Coupons.add(admin, code, with(fixed(500_00), "totalLimit", 1));
    long total = quote(browser, home, "ONLINE", code).required("totalPaise").asLong();
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total, code));
    UUID id = idOf(database, order.required("number").asString());
    await().atMost(Duration.ofSeconds(10)).until(() -> "USED".equals(couponUseOf(database, id)));

    states.move(
        new Move(
            new OrderId(id),
            OrderStatus.PENDING_PAYMENT,
            OrderStatus.CANCELLED,
            Mover.shopper(new UserId(shopper.id())),
            null,
            UUID.randomUUID()));

    await().atMost(Duration.ofSeconds(10)).until(() -> "RELEASED".equals(couponUseOf(database, id)));
    assertThat(Coupons.read(admin, coupon).required("uses").asInt()).isZero();
    assertThat(database.queryForObject("SELECT coupon_code FROM orders.orders WHERE id = ?", String.class, id))
        .as("the order keeps what it was placed with")
        .isEqualTo(code);
  }

  /** K10: somebody who guesses codes gets 60 tries in 15 minutes; the page without a code goes on working. */
  @Test
  void guessingCodesIsLimited() {
    for (int i = 0; i < 60; i++) {
      assertThat(quote(browser, home, "ONLINE", newCode()).required("coupon").required("outcome").asString())
          .isEqualTo("NOT_FOUND");
    }

    Answer refused =
        browser.post(Checkout.QUOTE, Map.of("addressId", home, "paymentMethod", "ONLINE", "couponCode", newCode()));

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(quote(browser, home, "ONLINE").required("totalPaise").asLong()).isPositive();
  }

  // Helpers.

  /** A new coupon that does not work for this shopper's phone, for the reason named. Returns its code. */
  private String couponThatIs(String why) {
    String code = newCode();
    switch (why) {
      case "NOT_FOUND" -> {}
      case "PAUSED" -> Coupons.status(admin, Coupons.add(admin, code, fixed(500_00)), "PAUSED");
      case "NOT_STARTED" ->
          Coupons.add(admin, code, with(fixed(500_00), "startsOn", today().plusDays(1).toString()));
      case "EXPIRED" ->
          Coupons.add(
              admin,
              code,
              with(
                  with(fixed(500_00), "startsOn", today().minusDays(10).toString()),
                  "endsOn",
                  today().minusDays(1).toString()));
      case "USED_UP" -> {
        String coupon = Coupons.add(admin, code, with(fixed(500_00), "totalLimit", 1));
        database.update(
            """
            INSERT INTO promotion.coupon_redemptions
                   (order_id, coupon_id, user_id, discount_paise, redeemed_at, held_until)
            VALUES (gen_random_uuid(), ?::uuid, gen_random_uuid(), 50000, now(), now() + interval '30 minutes')
            """,
            coupon);
      }
      case "BELOW_MINIMUM" -> Coupons.add(admin, code, with(fixed(500_00), "minimumOrderPaise", PHONE + 1));
      default -> throw new IllegalArgumentException(why);
    }
    return code;
  }
}
