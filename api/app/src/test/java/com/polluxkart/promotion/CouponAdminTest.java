package com.polluxkart.promotion;

import static com.polluxkart.Browser.atOnce;
import static com.polluxkart.promotion.Coupons.COUPONS;
import static com.polluxkart.promotion.Coupons.JSON;
import static com.polluxkart.promotion.Coupons.add;
import static com.polluxkart.promotion.Coupons.change;
import static com.polluxkart.promotion.Coupons.fixed;
import static com.polluxkart.promotion.Coupons.form;
import static com.polluxkart.promotion.Coupons.newCode;
import static com.polluxkart.promotion.Coupons.percent;
import static com.polluxkart.promotion.Coupons.read;
import static com.polluxkart.promotion.Coupons.status;
import static com.polluxkart.promotion.Coupons.today;
import static com.polluxkart.promotion.Coupons.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** How admins keep the coupons: add, read, change, pause, and the trace that each change leaves. */
@IntegrationTest
class CouponAdminTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;

  @BeforeEach
  void anAdmin() {
    admin = people.admin(port);
    browser = admin.browser();
  }

  @Test
  void aCouponIsKeptAsTheAdminTypedItWithItsCodeInCapitals() {
    String code = newCode();
    var terms =
        with(with(with(percent(10), "maximumDiscountPaise", 50_000), "totalLimit", 100), "endsOn", "2099-12-31");

    String id = add(browser, "  " + code.toLowerCase(Locale.ROOT) + " ", terms);

    JsonNode coupon = read(browser, id);
    assertThat(coupon.required("code").asString()).isEqualTo(code);
    assertThat(coupon.required("kind").asString()).isEqualTo("PERCENT");
    assertThat(coupon.required("percent").asInt()).isEqualTo(10);
    assertThat(coupon.path("amountPaise").isNull()).isTrue();
    assertThat(coupon.required("maximumDiscountPaise").asLong()).isEqualTo(50_000);
    assertThat(coupon.path("minimumOrderPaise").isNull()).isTrue();
    assertThat(coupon.required("startsOn").asString()).isEqualTo(today().toString());
    assertThat(coupon.required("endsOn").asString()).isEqualTo("2099-12-31");
    assertThat(coupon.required("totalLimit").asInt()).isEqualTo(100);
    assertThat(coupon.required("perShopperLimit").asInt()).isEqualTo(1);
    assertThat(coupon.required("uses").asInt()).isZero();
    assertThat(coupon.required("status").asString()).isEqualTo("ACTIVE");
    assertThat(coupon.required("standing").asString()).isEqualTo("RUNNING");
    assertThat(coupon.required("version").asLong()).isZero();
    assertThat(idsInTheList()).as("the newest first").startsWith(id);
  }

  @Test
  void whereACouponStandsTodayIsWorkedOutFromItsDays() {
    String tomorrow = add(browser, newCode(), with(percent(10), "startsOn", today().plusDays(1).toString()));
    String yesterday =
        add(
            browser,
            newCode(),
            with(
                with(percent(10), "startsOn", today().minusDays(5).toString()),
                "endsOn",
                today().minusDays(1).toString()));
    String today = add(browser, newCode(), with(percent(10), "endsOn", today().toString()));

    assertThat(read(browser, tomorrow).required("standing").asString()).isEqualTo("NOT_STARTED");
    assertThat(read(browser, yesterday).required("standing").asString()).isEqualTo("ENDED");
    assertThat(read(browser, today).required("standing").asString()).as("its last day").isEqualTo("RUNNING");
  }

  @Test
  void aCodeThatIsTakenInOtherLettersIsRefused() {
    String code = newCode();
    add(browser, code, percent(10));

    Answer again = browser.post(COUPONS, form(code.toLowerCase(Locale.ROOT), fixed(10_000)));

    assertThat(again.status()).isEqualTo(409);
    assertThat(again.code()).isEqualTo("coupon_exists");
  }

  @ParameterizedTest
  @ValueSource(strings = {"AB", "ABCDEFGHIJKLMNOPQRSTU", "SAVE-10", "SAVE_10", "ŚAVE10", "", "   "})
  void aCodeIsThreeToTwentyLettersAndDigits(String code) {
    Answer answer = browser.post(COUPONS, form(code, percent(10)));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("coupon_code_invalid");
  }

  /** The edges of each number are the form's, and the database refuses anything past them too. */
  @ParameterizedTest
  @CsvSource({
    "percent, 0",
    "percent, 91",
    "maximumDiscountPaise, 99",
    "maximumDiscountPaise, 10000001",
    "minimumOrderPaise, 0",
    "minimumOrderPaise, 100000001",
    "totalLimit, 0",
    "totalLimit, 1000001",
    "perShopperLimit, 0",
    "perShopperLimit, 101"
  })
  void aNumberPastItsEdgeIsRefused(String field, long value) {
    Answer answer = browser.post(COUPONS, form(newCode(), with(percent(10), field, value)));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(JSON.readTree(answer.body()).path("errors").path(0).path("field").asString())
        .isEqualTo(field);
  }

  @Test
  void theEdgesThemselvesAreTaken() {
    var largest = with(with(percent(90), "maximumDiscountPaise", 10_000_000), "minimumOrderPaise", 100_000_000);
    add(browser, newCode(), with(with(largest, "totalLimit", 1_000_000), "perShopperLimit", 100));
    add(browser, newCode(), with(with(percent(1), "maximumDiscountPaise", 100), "minimumOrderPaise", 1));
    add(browser, newCode(), fixed(100));
    add(browser, newCode(), fixed(10_000_000));
    add(browser, newCode(), with(fixed(100), "totalLimit", 1));
  }

  @Test
  void aValueThatDoesNotFitItsKindIsRefused() {
    for (Map<String, Object> wrong :
        List.of(
            with(percent(10), "amountPaise", 10_000),
            with(percent(10), "percent", null),
            with(fixed(10_000), "percent", 10),
            with(fixed(10_000), "amountPaise", null),
            with(fixed(10_000), "maximumDiscountPaise", 10_000))) {
      Answer answer = browser.post(COUPONS, form(newCode(), wrong));
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).as(wrong.toString()).isEqualTo("coupon_value_invalid");
    }
  }

  @Test
  void aCouponCannotEndBeforeItStarts() {
    Answer answer =
        browser.post(
            COUPONS, form(newCode(), with(percent(10), "endsOn", today().minusDays(1).toString())));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("coupon_dates_invalid");
  }

  @Test
  void aChangeKeepsTheCodeAndTheUsesAndRaisesTheVersion() {
    String code = newCode();
    String id = add(browser, code, percent(10));

    assertThat(change(browser, id, with(fixed(50_000), "minimumOrderPaise", 200_000)).status()).isEqualTo(204);

    JsonNode after = read(browser, id);
    assertThat(after.required("code").asString()).isEqualTo(code);
    assertThat(after.required("kind").asString()).isEqualTo("FIXED");
    assertThat(after.path("percent").isNull()).isTrue();
    assertThat(after.required("amountPaise").asLong()).isEqualTo(50_000);
    assertThat(after.required("minimumOrderPaise").asLong()).isEqualTo(200_000);
    assertThat(after.required("version").asLong()).isEqualTo(1);
  }

  /** Or the second admin would bring back the old terms, without seeing that they had changed. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    String id = add(browser, newCode(), percent(10));
    change(browser, id, percent(20));

    Answer late = browser.put(COUPONS + "/" + id + "?version=0", percent(10));

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    assertThat(read(browser, id).required("percent").asInt()).isEqualTo(20);
  }

  @Test
  void twoAdminsWithTheSameCodeMakeOneCoupon() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      var form = form(newCode(), percent(10));

      List<Answer> answers = atOnce(() -> browser.post(COUPONS, form), () -> other.post(COUPONS, form));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
      assertThat(answers).extracting(Answer::code).containsExactlyInAnyOrder(null, "coupon_exists");
    }
  }

  @Test
  void aPausedCouponKeepsItsTermsAndItsVersionAndCanRunAgain() {
    String id = add(browser, newCode(), percent(10));

    assertThat(status(browser, id, "PAUSED").status()).isEqualTo(204);
    assertThat(read(browser, id).required("status").asString()).isEqualTo("PAUSED");
    assertThat(read(browser, id).required("standing").asString()).isEqualTo("PAUSED");
    assertThat(status(browser, id, "PAUSED").status()).as("a second time").isEqualTo(204);
    assertThat(change(browser, id, percent(15)).status()).as("its form saved").isEqualTo(204);
    assertThat(read(browser, id).required("status").asString()).as("stays paused").isEqualTo("PAUSED");

    assertThat(status(browser, id, "ACTIVE").status()).isEqualTo(204);
    assertThat(read(browser, id).required("standing").asString()).isEqualTo("RUNNING");
    assertThat(read(browser, id).required("version").asLong()).isEqualTo(1);
    assertThat(status(browser, id, "GONE").status()).isEqualTo(400);
  }

  @Test
  void aTotalLimitBelowTheUsesIsRefused() {
    String id = add(browser, newCode(), with(percent(10), "totalLimit", 10));
    useUp(id, 3);

    Answer below = change(browser, id, with(percent(10), "totalLimit", 2));

    assertThat(below.status()).isEqualTo(409);
    assertThat(below.code()).isEqualTo("coupon_limit_below_uses");
    assertThat(change(browser, id, with(percent(10), "totalLimit", 3)).status())
        .as("the uses themselves")
        .isEqualTo(204);
    assertThat(read(browser, id).required("uses").asInt()).isEqualTo(3);
    assertThat(read(browser, id).required("standing").asString()).isEqualTo("USED_UP");
  }

  @Test
  void aCouponThatDoesNotExistIsNotFound() {
    String nobody = COUPONS + "/" + UUID.randomUUID();

    for (Answer answer :
        List.of(
            browser.get(nobody),
            browser.put(nobody + "?version=0", percent(10)),
            browser.put(nobody + "/status", Map.of("status", "PAUSED")))) {
      assertThat(answer.status()).isEqualTo(404);
      assertThat(answer.code()).isEqualTo("coupon_not_found");
    }
  }

  /** It is paused instead, so that the orders that used it keep what they were sold with. */
  @Test
  void aCouponCannotBeDeleted() {
    String id = add(browser, newCode(), percent(10));

    assertThat(browser.delete(COUPONS + "/" + id).status()).isEqualTo(405);
    assertThat(read(browser, id).required("percent").asInt()).isEqualTo(10);
  }

  @Test
  void onlyAnAdminReadsOrChangesCoupons() {
    String id = add(browser, newCode(), percent(10));
    Browser customer = people.shopper(port).browser();
    Browser stranger = new Browser(port);

    for (Answer answer :
        List.of(
            customer.get(COUPONS),
            customer.get(COUPONS + "/" + id),
            customer.post(COUPONS, form(newCode(), percent(90))),
            customer.put(COUPONS + "/" + id + "?version=0", percent(90)),
            customer.put(COUPONS + "/" + id + "/status", Map.of("status", "PAUSED")))) {
      assertThat(answer.status()).isEqualTo(403);
      assertThat(answer.code()).isEqualTo("forbidden");
    }
    assertThat(stranger.get(COUPONS).status()).isEqualTo(401);
    assertThat(stranger.post(COUPONS, form(newCode(), percent(90))).status()).isIn(401, 403);
    assertThat(read(browser, id).required("percent").asInt()).isEqualTo(10);
    assertThat(read(browser, id).required("status").asString()).isEqualTo("ACTIVE");
  }

  @Test
  void everyChangeIsInTheHistoryAndNothingElse() {
    String code = newCode();
    String id = add(browser, code, with(percent(10), "totalLimit", 100));
    change(browser, id, with(with(percent(15), "totalLimit", 100), "maximumDiscountPaise", 50_000));
    // Nothing is different afterwards, so nothing is written down, and the version stays.
    var same = with(with(percent(15), "totalLimit", 100), "maximumDiscountPaise", 50_000);
    assertThat(change(browser, id, same).status()).isEqualTo(204);
    assertThat(read(browser, id).required("version").asLong()).isEqualTo(1);
    status(browser, id, "PAUSED");
    status(browser, id, "PAUSED");
    status(browser, id, "ACTIVE");
    String day = today().toString();

    assertThat(AuditLog.of(database, admin, id, 4))
        .containsExactly(
            ("COUPON_ADDED COUPON_CODE null->%s, COUPON_KIND null->PERCENT, COUPON_PERCENT null->10,"
                    + " COUPON_PER_SHOPPER_LIMIT null->1, COUPON_STARTS_ON null->%s, COUPON_TOTAL_LIMIT null->100")
                .formatted(code, day),
            "COUPON_CHANGED COUPON_MAXIMUM_DISCOUNT_PAISE null->50000, COUPON_PERCENT 10->15",
            "COUPON_PAUSED COUPON_STATUS ACTIVE->PAUSED",
            "COUPON_RESUMED COUPON_STATUS PAUSED->ACTIVE");
  }

  /** The program may not count uses itself: only the uses' own rows do, through the database. */
  @Test
  void theProgramCannotChangeTheCountOfUses() {
    String id = add(browser, newCode(), with(percent(10), "totalLimit", 5));

    assertThatThrownBy(() -> database.update("UPDATE promotion.coupons SET uses = 5 WHERE id = ?::uuid", id))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(read(browser, id).required("uses").asInt()).isZero();
  }

  // Helpers.

  /** As many uses as orders that used the coupon, as placement leaves them. */
  private void useUp(String coupon, int uses) {
    for (int i = 0; i < uses; i++) {
      UUID order = UUID.randomUUID();
      database.update(
          """
          INSERT INTO promotion.coupon_redemptions
                 (order_id, coupon_id, user_id, discount_paise, redeemed_at, held_until)
          VALUES (?, ?::uuid, ?, 1000, now(), now() + interval '30 minutes')
          """,
          order,
          coupon,
          UUID.randomUUID());
      database.update("UPDATE promotion.coupon_redemptions SET status = 'USED' WHERE order_id = ?", order);
    }
  }

  private List<String> idsInTheList() {
    JsonNode items = JSON.readTree(browser.get(COUPONS).body()).required("items");
    return StreamSupport.stream(items.spliterator(), false).map(item -> item.required("id").asString()).toList();
  }
}
