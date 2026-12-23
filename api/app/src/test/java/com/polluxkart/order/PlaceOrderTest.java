package com.polluxkart.order;

import static com.polluxkart.order.Checkout.JSON;
import static com.polluxkart.order.Checkout.ORDERS;
import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.addressForm;
import static com.polluxkart.order.Checkout.asked;
import static com.polluxkart.order.Checkout.attemptsOf;
import static com.polluxkart.order.Checkout.everything;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.quote;
import static com.polluxkart.order.Checkout.reservationsOf;
import static com.polluxkart.order.Checkout.stockOf;
import static com.polluxkart.order.Checkout.totalOf;
import static com.polluxkart.order.Checkout.withoutRequestId;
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
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shared.UserId;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Placing an order as the checkout page places it: a signed-in shopper's browser, through every filter, with a cart,
 * a saved address, a pincode in the directory and a delivery area that admins made. Every row that it writes is read
 * back from its table. The ids are those of the test plan, docs/design/test/issue-133-order-placement.md.
 */
@IntegrationTest
class PlaceOrderTest {

  /** Pincodes that no other test uses: 320000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(320_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private DataSource dataSource;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;

  private Person admin;
  private Store store;
  private String black;
  private String blue;
  private String cover;
  private Person shopper;
  private Browser browser;
  private String lucknow;
  private String bengaluru;
  private String surat;
  private String kochi;

  @BeforeEach
  void aShopThatDeliversAndAShopper() {
    asANewShopHasIt();
    admin = people.admin(port);
    store = new Store(admin.browser(), database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    cover = store.cover("Clear Case");
    // A cover is taxed at 5%, so the order has two rates.
    database.update(
        "UPDATE catalog.products SET gst_rate_bps = 500 WHERE id = (SELECT product_id FROM catalog.skus WHERE id = ?::uuid)",
        cover);
    for (String sku : List.of(black, blue, cover)) {
      store.receive(sku, 20);
    }
    shopper = people.shopper(port);
    browser = shopper.browser();
    int first = NEXT.getAndAdd(10);
    lucknow = String.valueOf(first);
    bengaluru = String.valueOf(first + 1);
    surat = String.valueOf(first + 2);
    kochi = String.valueOf(first + 3);
    directory.importDirectory(
        Areas.file(
            lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95",
            bengaluru + ",BENGALURU,KARNATAKA,12.97,77.59",
            surat + ",SURAT,GUJARAT,21.17,72.83",
            kochi + ",ERNAKULAM,KERALA,9.98,76.28"));
    areas.add(
        ADMIN,
        Areas.inDays("Our part of India", Areas.states(IndianState.UTTAR_PRADESH, IndianState.KARNATAKA), 2, 4, true),
        AreaPlace.FIRST);
    areas.add(ADMIN, Areas.inDays("Gujarat", Areas.states(IndianState.GUJARAT), 3, 6, false), AreaPlace.FIRST);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 0, free_from_paise = NULL");
    Areas.asANewShopHasThem(database);
  }

  /** H1: two phones and a cover, paid online, inside Uttar Pradesh. */
  @Test
  void anOrderIsPlacedWithItsStockHeldAndEveryRowWritten() {
    add(browser, cover, 1);
    add(browser, black, 2);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    JsonNode quote = quote(browser, home, "ONLINE");
    long total = quote.required("totalPaise").asLong();
    String key = UUID.randomUUID().toString();
    Instant before = Instant.now();

    JsonNode order = placed(place(browser, key, home, "ONLINE", total));

    assertThat(total).isEqualTo(8_999_700L);
    assertThat(order.propertyNames()).containsExactly("number", "status", "paymentMethod", "totalPaise", "placedAt");
    assertThat(order.required("number").asString()).matches(OurShop.LETTERS + "[0-9]{4}-[0-9]{5,}");
    assertThat(order.required("status").asString()).isEqualTo("PENDING_PAYMENT");
    assertThat(order.required("paymentMethod").asString()).isEqualTo("ONLINE");
    assertThat(order.required("totalPaise").asLong()).isEqualTo(total);
    Instant placedAt = Instant.parse(order.required("placedAt").asString());
    assertThat(placedAt).isBetween(before.minusSeconds(1), Instant.now());
    UUID id = idOf(database, order.required("number").asString());

    Map<String, Object> saved = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", id);
    assertThat(saved.get("user_id")).isEqualTo(shopper.id());
    assertThat(saved)
        .containsEntry("status", "PENDING_PAYMENT")
        .containsEntry("payment_method", "ONLINE")
        .containsEntry("payment_status", "AWAITING")
        .containsEntry("units", 3)
        .containsEntry("goods_paise", 8_999_700L)
        .containsEntry("discount_paise", 0L)
        .containsEntry("delivery_fee_paise", 0L)
        .containsEntry("total_paise", 8_999_700L)
        .containsEntry("taxable_paise", 7_941_624L)
        .containsEntry("cgst_paise", 529_038L)
        .containsEntry("sgst_paise", 529_038L)
        .containsEntry("igst_paise", 0L)
        .containsEntry("supply", "WITHIN_STATE")
        .containsEntry("place_of_supply", "UTTAR_PRADESH")
        .containsEntry("shop_state", "UTTAR_PRADESH")
        .containsEntry("deliver_to", "Priya Sharma")
        .containsEntry("phone", "9876543210")
        .containsEntry("line1", "Flat 4B, Lotus Apartments")
        .containsEntry("landmark", "Next to the post office")
        .containsEntry("city", "Somewhere")
        .containsEntry("state", "UTTAR_PRADESH")
        .containsEntry("pincode", lucknow)
        .containsEntry("district", "Lucknow")
        .containsEntry("fewest_days", 2)
        .containsEntry("most_days", 4)
        .containsEntry("version", 0L);
    List<Map<String, Object>> lines =
        database.queryForList(
            """
            SELECT position, cast(sku_id AS text) AS sku, name, choices, hsn_code, gst_rate_bps, mrp_paise,
                   unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
                   igst_paise, picture ->> 'alt' AS alt
              FROM orders.order_items WHERE order_id = ? ORDER BY position
            """,
            id);
    assertThat(lines).hasSize(2);
    assertThat(lines.get(0).values())
        .containsExactly(
            1, black, "Galaxy A56", "Black", "8517", 1800, 3_499_900L, 2_999_900L, 2, 5_999_800L, 0L,
            5_084_576L, 457_612L, 457_612L, 0L, "Galaxy A56, the box");
    assertThat(lines.get(1).values())
        .containsExactly(
            2, cover, "Clear Case", "", "8517", 500, 3_499_900L, 2_999_900L, 1, 2_999_900L, 0L,
            2_857_048L, 71_426L, 71_426L, 0L, "Clear Case from the front");
    assertThat(
            database.queryForList(
                "SELECT coalesce(from_status, '-') || ' ' || to_status || ' ' || actor || ' ' || actor_id"
                    + " FROM orders.order_status_history WHERE order_id = ?",
                String.class,
                id))
        .containsExactly("- PENDING_PAYMENT SHOPPER " + shopper.id());
    assertThat(
            database.queryForList(
                "SELECT state FROM orders.attempts WHERE user_id = ? AND idempotency_key = ?::uuid AND order_id = ?",
                String.class,
                shopper.id(),
                key,
                id))
        .containsExactly("PLACED");
    Map<String, Object> held =
        database.queryForMap(
            """
            SELECT id, status, hold_minutes, extract(epoch FROM held_until - created_at) AS seconds
              FROM inventory.stock_reservations WHERE order_id = ?
            """,
            id);
    assertThat(held).containsEntry("status", "ACTIVE").containsEntry("hold_minutes", 30);
    assertThat(((Number) held.get("seconds")).intValue()).isEqualTo(30 * 60);
    assertThat(saved.get("reservation_id")).isEqualTo(held.get("id"));
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
    assertThat(stockOf(database, cover)).isEqualTo("20 on hand, 1 held");
    assertThat(published(id))
        .as("one event of the order, kept once for each of its listeners")
        .containsExactlyInAnyOrder("order.commit_cash_order", "order.order_placed_email", "order.use_coupon");
    assertThat(cartLinesOf(shopper.id())).as("the ordered lines left the cart").isEmpty();
  }

  /** H2: cash on delivery, where the area offers it. */
  @Test
  void aCashOrderIsConfirmedAndItsStockStaysHeld() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "CASH_ON_DELIVERY");

    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "CASH_ON_DELIVERY", total));

    assertThat(order.required("status").asString()).isEqualTo("CONFIRMED");
    assertThat(order.required("paymentMethod").asString()).isEqualTo("CASH_ON_DELIVERY");
    UUID id = idOf(database, order.required("number").asString());
    assertThat(database.queryForObject("SELECT payment_status FROM orders.orders WHERE id = ?", String.class, id))
        .isEqualTo("COD_PENDING");
    awaitListeners();
    assertThat(reservationsOf(database, id)).containsExactly("COMMITTED");
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 1 held");
  }

  /** H3: a double click, or a lost answer, places one order. */
  @Test
  void theSameAttemptAgainGetsTheSameAnswerAndNothingMore() {
    add(browser, black, 2);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    String key = UUID.randomUUID().toString();
    Answer first = place(browser, key, home, "ONLINE", total);
    placed(first);
    var after = everything(database);

    Answer second = place(browser, key, home, "ONLINE", total);
    Answer third = place(browser, key, home, "ONLINE", total);

    assertThat(second.status()).isEqualTo(201);
    assertThat(second.body()).isEqualTo(first.body());
    assertThat(third.body()).isEqualTo(first.body());
    assertThat(everything(database)).isEqualTo(after);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACED");
    assertThat(ordersOf(shopper.id())).isEqualTo(1);
    assertThat(stockOf(database, black)).isEqualTo("20 on hand, 2 held");
  }

  /** H4: the page makes a new key for other choices, so the same key with others is a mistake. */
  @Test
  void theSameKeyWithOtherChoicesIsRefusedAndChangesNothing() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    String office = address(browser, "KARNATAKA", bengaluru);
    long total = totalOf(browser, home, "ONLINE");
    String key = UUID.randomUUID().toString();
    placed(place(browser, key, home, "ONLINE", total));
    var after = everything(database);

    List<Answer> answers =
        List.of(
            place(browser, key, home, "ONLINE", total + 100),
            place(browser, key, office, "ONLINE", total),
            place(browser, key, home, "CASH_ON_DELIVERY", total));

    assertThat(answers).extracting(Answer::status).containsOnly(400);
    assertThat(answers).extracting(Answer::code).containsOnly("order_key_reused");
    assertThat(everything(database)).isEqualTo(after);
    assertThat(attemptsOf(database, shopper.id())).containsExactly("PLACED");
  }

  /** H5: every attempt has its own key. */
  @Test
  void withoutAKeyOrWithOneThatIsNoUuidNothingIsWritten() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    var before = everything(database);

    Answer none = browser.post(ORDERS, asked(home, "ONLINE", total));
    Answer wrong = place(browser, "order-1", home, "ONLINE", total);

    assertThat(none.status()).isEqualTo(400);
    assertThat(none.code()).isEqualTo("validation_failed");
    assertThat(none.body()).contains("\"field\":\"Idempotency-Key\"");
    assertThat(wrong.status()).isEqualTo(400);
    assertThat(wrong.code()).isEqualTo("validation_failed");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).isEmpty();
  }

  /** H6: the order is placed at exactly the total that the shopper saw, or not at all. */
  @Test
  void anotherTotalThanTheQuotesIsRefusedBeforeAnythingIsWritten() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    var before = everything(database);

    Answer more = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total + 1);
    Answer less = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total - 1);
    Answer missing =
        browser.postOnce(ORDERS, UUID.randomUUID().toString(), Map.of("addressId", home, "paymentMethod", "ONLINE"));

    assertThat(List.of(more, less)).extracting(Answer::status).containsOnly(409);
    assertThat(List.of(more, less)).extracting(Answer::code).containsOnly("price_changed");
    assertThat(missing.status()).isEqualTo(400);
    assertThat(missing.code()).isEqualTo("validation_failed");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).as("two runs, each stopped").containsExactly("STOPPED", "STOPPED");
  }

  /** H7: an admin changes the price, then the fee, while the shopper looks at the quote. */
  @Test
  void aChangeOfThePriceOrTheFeeAsksTheShopperAgain() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long seen = totalOf(browser, home, "ONLINE");
    store.reprice(store.productOf(black, database), black, "GALAXY-A56-BK", 27_999_00, "Black");

    Answer cheaper = place(browser, UUID.randomUUID().toString(), home, "ONLINE", seen);
    long now = totalOf(browser, home, "ONLINE");
    Answer rule = admin.browser().get("/api/v1/admin/checkout/delivery-fee");
    long version = JSON.readTree(rule.body()).required("version").asLong();
    var fee = new java.util.HashMap<String, Object>();
    fee.put("feePaise", 4_900);
    fee.put("freeFromPaise", null);
    Answer feeChanged = admin.browser().put("/api/v1/admin/checkout/delivery-fee?version=" + version, fee);
    assertThat(feeChanged.status()).as(feeChanged.body()).isEqualTo(204);
    Answer withAFee = place(browser, UUID.randomUUID().toString(), home, "ONLINE", now);
    long withFee = totalOf(browser, home, "ONLINE");
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", withFee));

    assertThat(List.of(seen, now, withFee)).containsExactly(2_999_900L, 2_799_900L, 2_804_800L);
    assertThat(List.of(cheaper, withAFee)).extracting(Answer::status).containsOnly(409);
    assertThat(List.of(cheaper, withAFee)).extracting(Answer::code).containsOnly("price_changed");
    assertThat(order.required("totalPaise").asLong()).isEqualTo(2_804_800L);
    UUID id = idOf(database, order.required("number").asString());
    assertThat(database.queryForObject("SELECT delivery_fee_paise FROM orders.orders WHERE id = ?", Long.class, id))
        .isEqualTo(4_900L);
    assertThat(ordersOf(shopper.id())).isEqualTo(1);
  }

  /** H8: what the quote lists as a problem stops the order, and nothing is written. */
  @Test
  void aQuoteWithAProblemPlacesNothing() {
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    String gujarat = address(browser, "GUJARAT", surat);
    String kerala = address(browser, "KERALA", kochi);
    // An empty cart.
    var before = everything(database);
    Answer empty = place(browser, UUID.randomUUID().toString(), home, "ONLINE", 0);
    assertThat(everything(database)).isEqualTo(before);
    add(browser, black, 1);
    long total = totalOf(browser, home, "ONLINE");
    before = everything(database);

    Answer cashNotOffered = place(browser, UUID.randomUUID().toString(), gujarat, "CASH_ON_DELIVERY", total);
    Answer notDelivered = place(browser, UUID.randomUUID().toString(), kerala, "ONLINE", total);
    assertThat(everything(database)).isEqualTo(before);
    // The last units go to others between the add and the press.
    Store.hold(database, black, 20);
    before = everything(database);
    Answer outOfStock = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total);

    assertThat(quote(browser, gujarat, "CASH_ON_DELIVERY").required("problems").toString())
        .contains("CASH_NOT_OFFERED");
    assertThat(quote(browser, kerala, "ONLINE").required("problems").toString()).contains("NOT_DELIVERED");
    assertThat(List.of(empty, cashNotOffered, notDelivered, outOfStock))
        .extracting(Answer::status)
        .containsOnly(409);
    // A rule of cash has its own code since #134, because paying online lifts it.
    assertThat(List.of(empty, cashNotOffered, notDelivered, outOfStock))
        .extracting(Answer::code)
        .containsExactly("order_not_ready", "cod_not_available", "order_not_ready", "order_not_ready");
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).hasSize(4).containsOnly("STOPPED");
  }

  /** H9: an address of somebody else is answered exactly as one that does not exist. */
  @Test
  void anotherShoppersAddressIsNotFoundAsOneThatDoesNotExist() {
    add(browser, black, 1);
    Person other = people.shopper(port);
    String theirs = address(other.browser(), "UTTAR_PRADESH", lucknow);
    var before = everything(database);

    Answer someoneElses = place(browser, UUID.randomUUID().toString(), theirs, "ONLINE", 2_999_900);
    Answer nobodys = place(browser, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "ONLINE", 2_999_900);

    assertThat(someoneElses.status()).isEqualTo(404);
    assertThat(someoneElses.code()).isEqualTo("delivery_address_not_found");
    assertThat(withoutRequestId(someoneElses.body())).isEqualTo(withoutRequestId(nobodys.body()));
    assertThat(someoneElses.body()).doesNotContain(theirs, "Priya", "Lotus", lucknow);
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).containsOnly("STOPPED");
  }

  /** H10: only a shopper who is signed in, from the shop's own pages. */
  @Test
  void aStrangerAndARequestFromAnotherSiteAreRefused() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    var before = everything(database);

    Answer stranger = place(new Browser(port), UUID.randomUUID().toString(), home, "ONLINE", total);
    Answer forged =
        place(people.anotherDevice(shopper, port).withoutCsrfCookie(), UUID.randomUUID().toString(), home, "ONLINE", total);

    assertThat(stranger.status()).isEqualTo(401);
    assertThat(forged.status()).isEqualTo(403);
    assertThat(everything(database)).isEqualTo(before);
    assertThat(attemptsOf(database, shopper.id())).isEmpty();
  }

  /** H11: ten attempts in 15 minutes, and a repeat of one is no attempt. */
  @Test
  void theEleventhAttemptWaitsAndARepeatIsStillAnswered() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    String key = UUID.randomUUID().toString();
    Answer first = place(browser, key, home, "ONLINE", total);
    placed(first);
    // The order took the line out of the cart, and the shopper puts it in again.
    add(browser, black, 1);
    for (int attempt = 2; attempt <= 10; attempt++) {
      Answer answer = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total + attempt);
      assertThat(answer.code()).as("attempt %d", attempt).isEqualTo("price_changed");
    }

    Answer eleventh = place(browser, UUID.randomUUID().toString(), home, "ONLINE", total);
    Answer repeat = place(browser, key, home, "ONLINE", total);

    assertThat(eleventh.status()).isEqualTo(429);
    assertThat(eleventh.code()).isEqualTo("rate_limited");
    assertThat(eleventh.retryAfter()).isNotBlank();
    assertThat(attemptsOf(database, shopper.id())).as("the eleventh left no attempt").hasSize(10);
    assertThat(repeat.status()).isEqualTo(201);
    assertThat(repeat.body()).isEqualTo(first.body());
    assertThat(people.shopper(port).browser().postOnce(ORDERS, UUID.randomUUID().toString(), asked(home, "ONLINE", total)).code())
        .as("another shopper has attempts of their own")
        .isNotEqualTo("rate_limited");
  }

  /** H12: what was bought, at which price, to where, stays as it was. */
  @Test
  void laterChangesOfTheProductAndTheAddressNeverReachTheOrder() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    JsonNode order = placed(place(browser, UUID.randomUUID().toString(), home, "ONLINE", total));
    UUID id = idOf(database, order.required("number").asString());
    var asPlaced = rowsOf(id);
    String product = store.productOf(black, database);

    store.rename(product, "Galaxy A56 5G");
    store.reprice(product, black, "GALAXY-A56-BK", 24_999_00, "Black");
    store.newPicture(product, "Galaxy A56 5G, new box");
    store.archive(product);
    Answer changed = browser.put("/api/v1/me/addresses/" + home, addressForm("UTTAR_PRADESH", lucknow, "Moved away"));
    Answer deleted = browser.delete("/api/v1/me/addresses/" + home);

    assertThat(List.of(changed.status(), deleted.status())).allSatisfy(status -> assertThat(status).isBetween(200, 204));
    assertThat(rowsOf(id)).isEqualTo(asPlaced);
    assertThat(asPlaced.toString()).contains("Galaxy A56, the box", "Flat 4B, Lotus Apartments", "2999900");
    Answer copy = browser.post("/api/v1/me/data-export", Map.of());
    assertThat(copy.status()).as(copy.body()).isEqualTo(200);
    JsonNode exported = JSON.readTree(copy.body()).required("orders");
    assertThat(exported).hasSize(1);
    assertThat(exported.get(0).required("number").asString()).isEqualTo(order.required("number").asString());
    assertThat(exported.get(0).required("deliverTo").required("line1").asString())
        .isEqualTo("Flat 4B, Lotus Apartments");
    JsonNode line = exported.get(0).required("lines").get(0);
    assertThat(line.required("product").asString()).isEqualTo("Galaxy A56");
    assertThat(line.required("priceOfOne").asString()).isEqualTo("29999.00 rupees");
  }

  /** H13: a repeat is answered with its order, whatever the prices are now. */
  @Test
  void aRepeatAfterThePriceChangedIsStillTheOrder() {
    add(browser, black, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    String key = UUID.randomUUID().toString();
    Answer first = place(browser, key, home, "ONLINE", total);
    placed(first);
    store.reprice(store.productOf(black, database), black, "GALAXY-A56-BK", 27_999_00, "Black");

    Answer repeat = place(browser, key, home, "ONLINE", total);

    assertThat(repeat.status()).isEqualTo(201);
    assertThat(repeat.body()).isEqualTo(first.body());
  }

  /**
   * H15: the quote sees the last unit, and another hold takes it before inventory decides. The hold is played by a
   * transaction of the test, so the moment is certain.
   */
  @Test
  void theLastUnitTakenBetweenTheQuoteAndTheHoldIsRefusedAndLeavesNothingHeld() throws Exception {
    String key = UUID.randomUUID().toString();
    Answer refused = refusedForTheLastUnit(key);

    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("not_enough_stock");
    Map<String, Object> attempt = attemptOf(key);
    assertThat(attempt).containsEntry("state", "STOPPED");
    assertThat(reservationsOf(database, (UUID) attempt.get("order_id"))).doesNotContain("ACTIVE");
    assertThat(ordersOf(shopper.id())).isZero();
    assertThat(stockOf(database, blue)).isEqualTo("20 on hand, 20 held");
  }

  /** H14: the same attempt again once units arrive places it, as a new run with an order of its own. */
  @Test
  void theSameKeyAfterARefusalForStockPlacesTheOrderOnceUnitsArrive() throws Exception {
    String key = UUID.randomUUID().toString();
    assertThat(refusedForTheLastUnit(key).code()).isEqualTo("not_enough_stock");
    UUID stopped = (UUID) attemptOf(key).get("order_id");
    store.receive(blue, 5);
    String home = database.queryForObject(
        "SELECT cast(id AS text) FROM identity.addresses WHERE user_id = ?", String.class, shopper.id());

    JsonNode order = placed(place(browser, key, home, "ONLINE", 3_199_900));

    UUID id = idOf(database, order.required("number").asString());
    assertThat(id).as("a new run has a new order").isNotEqualTo(stopped);
    assertThat(attemptOf(key)).containsEntry("state", "PLACED").containsEntry("order_id", id);
    assertThat(reservationsOf(database, id)).containsExactly("ACTIVE");
    assertThat(stockOf(database, blue)).isEqualTo("25 on hand, 21 held");
  }

  // Helpers.

  /**
   * One unit of blue left, which a hold of the test takes in a transaction that it has not ended. The quote reads what
   * is saved, and sees the unit; inventory waits for the stock row, and finds it gone once the test ends its
   * transaction.
   */
  private Answer refusedForTheLastUnit(String key) throws Exception {
    Store.hold(database, blue, 19);
    add(browser, blue, 1);
    String home = address(browser, "UTTAR_PRADESH", lucknow);
    long total = totalOf(browser, home, "ONLINE");
    try (Connection other = dataSource.getConnection()) {
      other.setAutoCommit(false);
      try (var take =
          other.prepareStatement(
              """
              INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
              VALUES (?, 'RESERVE', 0, 1, gen_random_uuid())
              """)) {
        take.setObject(1, UUID.fromString(blue));
        take.executeUpdate();
      }
      CompletableFuture<Answer> placing =
          CompletableFuture.supplyAsync(() -> place(browser, key, home, "ONLINE", total));
      untilSomebodyWaitsForALock();
      other.commit();
      return placing.get(20, TimeUnit.SECONDS);
    }
  }

  private void untilSomebodyWaitsForALock() throws InterruptedException {
    String waiting =
        "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()";
    for (int tries = 0; tries < 400; tries++) {
      if (database.queryForObject(waiting, Integer.class) > 0) {
        return;
      }
      Thread.sleep(25);
    }
    throw new AssertionError("the placement never waited for the stock row");
  }

  private Map<String, Object> attemptOf(String key) {
    return database.queryForMap(
        "SELECT state, order_id FROM orders.attempts WHERE user_id = ? AND idempotency_key = ?::uuid",
        shopper.id(),
        key);
  }

  /** The order and its lines, every column. */
  private List<String> rowsOf(UUID order) {
    return database.queryForList(
        """
        SELECT row_to_json(o)::text FROM orders.orders o WHERE id = ?
        UNION ALL SELECT row_to_json(i)::text FROM (SELECT * FROM orders.order_items WHERE order_id = ? ORDER BY position) i
        """,
        String.class,
        order,
        order);
  }

  private int ordersOf(UUID shopper) {
    return database.queryForObject("SELECT count(*) FROM orders.orders WHERE user_id = ?", Integer.class, shopper);
  }

  private List<String> cartLinesOf(UUID shopper) {
    return database.queryForList(
        """
        SELECT cast(item.sku_id AS text) FROM cart.cart_items item JOIN cart.carts cart ON cart.id = item.cart_id
         WHERE cart.user_id = ?
        """,
        String.class,
        shopper);
  }

  /** The listeners that got the event of this order, each as often as it got it. */
  private List<String> published(UUID order) {
    return database.queryForList(
        """
        SELECT listener_id FROM platform.event_publication
         WHERE event_type LIKE '%OrderPlaced' AND serialized_event LIKE ?
        """,
        String.class,
        "%" + order + "%");
  }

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
}
