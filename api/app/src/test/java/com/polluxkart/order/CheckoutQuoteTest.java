package com.polluxkart.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.ServiceCalls;
import com.polluxkart.Statements;
import com.polluxkart.cart.Store;
import com.polluxkart.catalog.Shelf;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The checkout quote, asked as the page asks it: a signed-in shopper's browser, through every filter, with a cart, a
 * saved address, a pincode in the directory and a delivery area that admins made. Each test takes pincodes of its
 * own, and puts the areas back as a new shop has them.
 */
@IntegrationTest
class CheckoutQuoteTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String QUOTE = "/api/v1/checkout/quote";

  /** Pincodes that no other test uses: 300000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(300_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private Statements statements;
  @Autowired private ServiceCalls calls;

  private Store store;
  private String black;
  private String blue;
  private String cover;
  private Person shopper;
  private String lucknow;
  private String bengaluru;

  @BeforeEach
  void aShopperWithACartAndTwoPincodes() {
    Browser admin = people.admin(port).browser();
    store = new Store(admin, database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    cover = store.cover("Clear Case");
    // A cover is taxed at 5%, so the quote has two rates.
    database.update(
        "UPDATE catalog.products SET gst_rate_bps = 500 WHERE id = (SELECT product_id FROM catalog.skus WHERE id = ?::uuid)",
        cover);
    for (String sku : List.of(black, blue, cover)) {
      store.receive(sku, 20);
    }
    shopper = people.shopper(port);
    int first = NEXT.getAndAdd(10);
    lucknow = String.valueOf(first);
    bengaluru = String.valueOf(first + 1);
    directory.importDirectory(
        Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95", bengaluru + ",BENGALURU,KARNATAKA,12.97,77.59"));
    areas.add(
        ADMIN,
        Areas.inDays("Our part of India", Areas.states(IndianState.UTTAR_PRADESH, IndianState.KARNATAKA), 2, 4, false),
        AreaPlace.FIRST);
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  /**
   * Two of the phone at Rs 29,999 and 18%, and the cover at Rs 29,999 and 5%, to Lucknow, inside Uttar Pradesh: CGST
   * and SGST, every amount worked out by hand in the test plan.
   */
  @Test
  void theQuoteHasEveryAmountFromTodaysPricesAndTheTaxEngine() {
    add(cover, 1);
    add(black, 2);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    JsonNode quote = quote(shopper.browser(), home, "ONLINE");

    assertThat(quote.required("lines")).hasSize(2);
    JsonNode phone = quote.required("lines").get(0);
    assertThat(phone.required("sku").asString()).as("the newest line first").isEqualTo(black);
    assertThat(phone.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(phone.required("choices").asString()).isEqualTo("Black");
    assertThat(phone.required("quantity").asInt()).isEqualTo(2);
    assertThat(phone.required("stock").asString()).isEqualTo("IN_STOCK");
    assertThat(amounts(phone, "unitPricePaise", "mrpPaise", "amountPaise", "discountPaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(2_999_900L, 3_499_900L, 5_999_800L, 0L, 5_084_576L, 457_612L, 457_612L, 0L);
    assertThat(phone.required("gstRateBps").asInt()).isEqualTo(1800);
    assertThat(phone.required("hsnCode").asString()).isEqualTo("8517");
    assertThat(phone.required("picture").required("alt").asString()).isEqualTo("Galaxy A56, the box");
    JsonNode theCover = quote.required("lines").get(1);
    assertThat(amounts(theCover, "amountPaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(2_999_900L, 2_857_048L, 71_426L, 71_426L, 0L);
    assertThat(theCover.required("gstRateBps").asInt()).isEqualTo(500);
    assertThat(quote.required("units").asInt()).isEqualTo(3);
    assertThat(amounts(quote, "goodsPaise", "discountPaise", "totalPaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(8_999_700L, 0L, 8_999_700L, 7_941_624L, 529_038L, 529_038L, 0L);
    JsonNode delivery = quote.required("delivery");
    assertThat(amounts(delivery, "feePaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise")).containsOnly(0L);
    assertThat(delivery.required("freeFromPaise").isNull()).as("a new shop delivers free (#132)").isTrue();
    assertThat(delivery.required("outcome").asString()).isEqualTo("IN_DAYS");
    assertThat(delivery.required("district").asString()).isEqualTo("Lucknow");
    assertThat(delivery.required("state").asString()).isEqualTo("UTTAR_PRADESH");
    assertThat(delivery.required("fewestDays").asInt()).isEqualTo(2);
    assertThat(delivery.required("mostDays").asInt()).isEqualTo(4);
    assertThat(quote.required("placeOfSupply").asString()).isEqualTo("UTTAR_PRADESH");
    assertThat(quote.required("supply").asString()).isEqualTo("WITHIN_STATE");
    assertThat(quote.required("paymentMethod").asString()).isEqualTo("ONLINE");
    // Told also when online is chosen: this area offers no cash (#134).
    assertThat(quote.required("cash").toString())
        .isEqualTo(
            "{\"refusals\":[\"CASH_NOT_OFFERED\"],\"feePaise\":0,\"mostTotalPaise\":5000000,\"openOrdersMost\":2,\"openOrders\":0}");
    assertThat(quote.required("problems")).isEmpty();
  }

  @Test
  void toAnotherStateTheGstIsIgst() {
    add(cover, 1);
    add(black, 2);
    String office = address(shopper.browser(), "KARNATAKA", bengaluru);

    JsonNode quote = quote(shopper.browser(), office, "ONLINE");

    assertThat(quote.required("supply").asString()).isEqualTo("BETWEEN_STATES");
    assertThat(quote.required("placeOfSupply").asString()).isEqualTo("KARNATAKA");
    assertThat(amounts(quote, "totalPaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(8_999_700L, 7_941_624L, 0L, 0L, 1_058_076L);
  }

  /** The cart remembers the price that the shopper saw only for its notice, and the quote never takes it. */
  @Test
  void theQuoteTakesTodaysPriceAndNeverThePriceThatTheCartRemembers() {
    assertThat(
            shopper.browser().post(Store.ITEMS, Map.of("sku", black, "quantity", 1, "priceSeenPaise", 1_00)).status())
        .isEqualTo(200);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    JsonNode quote = quote(shopper.browser(), home, "ONLINE");

    assertThat(quote.required("lines").get(0).required("unitPricePaise").asLong()).isEqualTo(2_999_900L);
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(2_999_900L);
  }

  @Test
  void anotherShoppersAddressIsAsUnknownAsOneThatDoesNotExist() {
    add(black, 1);
    Person other = people.shopper(port);
    String theirs = address(other.browser(), "UTTAR_PRADESH", lucknow);

    Answer stolen = ask(shopper.browser(), theirs, "ONLINE");
    Answer unknown = ask(shopper.browser(), UUID.randomUUID().toString(), "ONLINE");

    assertThat(stolen.status()).isEqualTo(404);
    assertThat(stolen.code()).isEqualTo("delivery_address_not_found");
    assertThat(unknown.status()).isEqualTo(404);
    assertThat(unknown.code()).isEqualTo("delivery_address_not_found");
    assertThat(withoutRequestId(stolen.body())).isEqualTo(withoutRequestId(unknown.body()));
    assertThat(stolen.body()).doesNotContain(theirs, "Lucknow", "Priya");
  }

  @Test
  void aStrangerGetsNoQuote() {
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    Answer answer = ask(new Browser(port), home, "ONLINE");

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.code()).isEqualTo("unauthenticated");
  }

  @Test
  void aQuestionThatIsNotWholeIsRefused() {
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    assertThat(shopper.browser().post(QUOTE, Map.of("paymentMethod", "ONLINE")).code()).isEqualTo("validation_failed");
    assertThat(shopper.browser().post(QUOTE, Map.of("addressId", home)).code()).isEqualTo("validation_failed");
    assertThat(shopper.browser().post(QUOTE, Map.of("addressId", home, "paymentMethod", "CHEQUE")).code())
        .isEqualTo("malformed_body");
    assertThat(shopper.browser().post(QUOTE, Map.of("addressId", "home", "paymentMethod", "ONLINE")).code())
        .isEqualTo("malformed_body");
  }

  /** A quote writes nothing: asked twice, it answers the same, and the cart and the stock stay as they were. */
  @Test
  void aQuoteChangesNothing() {
    add(black, 2);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
    var before = everything();

    Answer first = ask(shopper.browser(), home, "ONLINE");
    Answer second = ask(shopper.browser(), home, "ONLINE");

    assertThat(first.status()).isEqualTo(200);
    assertThat(second.body()).isEqualTo(first.body());
    assertThat(everything()).isEqualTo(before);
    assertThat(shopper.browser().headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
  }

  /** A guest cart joins the account's only by a request of the cart, which the page sends first (#126). */
  @Test
  void onlyTheAccountsOwnCartIsQuoted() {
    add(black, 1);
    var guest = new Browser(port);
    assertThat(guest.post(Store.ITEMS, Map.of("sku", blue, "quantity", 1)).status()).isEqualTo(200);
    Browser both = shopper.browser().withCookie("__Host-pk_cart", guest.cookie("__Host-pk_cart"));
    String home = address(both, "UTTAR_PRADESH", lucknow);

    assertThat(quote(both, home, "ONLINE").required("lines"))
        .extracting(line -> line.required("sku").asString())
        .containsExactly(black);
    assertThat(both.get(Store.CART).status()).isEqualTo(200);
    assertThat(quote(both, home, "ONLINE").required("lines"))
        .extracting(line -> line.required("sku").asString())
        .containsExactlyInAnyOrder(black, blue);
  }

  @Test
  void aCartThatCannotBeOrderedAsItIsIsQuotedWithWhatToChange() {
    add(black, 3);
    add(blue, 1);
    add(cover, 1);
    Store.hold(database, black, 19);
    Store.hold(database, blue, 20);
    database.update("UPDATE catalog.skus SET is_active = false WHERE id = ?::uuid", cover);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    JsonNode quote = quote(shopper.browser(), home, "ONLINE");

    assertThat(quote.required("lines"))
        .extracting(line -> line.required("stock").asString())
        .containsExactly("NOT_ON_SALE", "OUT_OF_STOCK", "SHORT_OF_STOCK");
    JsonNode off = quote.required("lines").get(0);
    assertThat(off.required("amountPaise").isNull()).isTrue();
    assertThat(off.required("taxablePaise").isNull()).isTrue();
    assertThat(off.required("hsnCode").isNull()).isTrue();
    assertThat(quote.required("units").asInt()).isEqualTo(4);
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(3 * 2_999_900L + 3_199_900L);
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("LINES_TO_CHANGE");
  }

  @Test
  void anEmptyCartIsQuotedAsNothing() {
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    JsonNode quote = quote(shopper.browser(), home, "ONLINE");

    assertThat(quote.required("lines")).isEmpty();
    assertThat(quote.required("totalPaise").asLong()).isZero();
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("EMPTY_CART");
  }

  @Test
  void anAddressWhoseStateDoesNotFitItsPincodeIsTaxedByThePincodeAndMustBeCorrected() {
    add(black, 1);
    String wrong = address(shopper.browser(), "MAHARASHTRA", lucknow);

    JsonNode quote = quote(shopper.browser(), wrong, "ONLINE");

    assertThat(quote.required("placeOfSupply").asString()).isEqualTo("UTTAR_PRADESH");
    assertThat(quote.required("supply").asString()).isEqualTo("WITHIN_STATE");
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("STATE_DOES_NOT_FIT");
  }

  @Test
  void aPincodeThatTheDirectoryDoesNotKnowCannotBeDeliveredTo() {
    add(black, 1);
    String nowhere = address(shopper.browser(), "KARNATAKA", String.valueOf(NEXT.getAndAdd(10)));

    JsonNode quote = quote(shopper.browser(), nowhere, "ONLINE");

    assertThat(quote.required("delivery").required("outcome").asString()).isEqualTo("UNKNOWN_PINCODE");
    assertThat(quote.required("delivery").required("district").isNull()).isTrue();
    assertThat(quote.required("placeOfSupply").asString()).isEqualTo("KARNATAKA");
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("UNKNOWN_PINCODE");
  }

  @Test
  void cashOnDeliveryOnlyWhereAdminsOfferIt() {
    add(black, 1);
    String office = address(shopper.browser(), "KARNATAKA", bengaluru);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
    areas.add(ADMIN, Areas.inDays("Lucknow", Areas.pincodes(lucknow), 1, 2, true), AreaPlace.FIRST);

    JsonNode inCash = quote(shopper.browser(), home, "CASH_ON_DELIVERY");
    JsonNode notThere = quote(shopper.browser(), office, "CASH_ON_DELIVERY");

    assertThat(inCash.required("cash").required("refusals")).isEmpty();
    assertThat(inCash.required("problems")).isEmpty();
    assertThat(inCash.required("delivery").required("fewestDays").asInt()).isEqualTo(1);
    assertThat(notThere.required("cash").required("refusals"))
        .extracting(JsonNode::asString)
        .containsExactly("CASH_NOT_OFFERED");
    assertThat(notThere.required("problems")).extracting(JsonNode::asString).containsExactly("CASH_NOT_OFFERED");
    assertThat(quote(shopper.browser(), office, "ONLINE").required("problems")).isEmpty();
  }

  @Test
  void anAreaThatIsNotDeliveredToStopsTheOrder() {
    add(black, 1);
    areas.add(ADMIN, Areas.notDelivered("Not Lucknow yet", Areas.pincodes(lucknow)), AreaPlace.FIRST);
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);

    JsonNode quote = quote(shopper.browser(), home, "ONLINE");

    assertThat(quote.required("delivery").required("outcome").asString()).isEqualTo("NOT_DELIVERED");
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("NOT_DELIVERED");
  }

  /**
   * The same questions to the database and to the other services for a cart of 1 line or of 10, the rule of the
   * delivery fee (#132) included.
   */
  @Test
  void aCartOfTenLinesAsksNoMoreThanOneOfOne() {
    String home = address(shopper.browser(), "UTTAR_PRADESH", lucknow);
    add(black, 1);
    var one = asked(home);
    Shelf.copy(database, "Clear Case", 9);
    List<String> copies =
        database.queryForList(
            """
            SELECT cast(sku.id AS text) FROM catalog.skus sku JOIN catalog.products product ON product.id = sku.product_id
             WHERE product.name LIKE 'Clear Case %'
            """,
            String.class);
    assertThat(copies).hasSize(9);
    for (String copy : copies) {
      store.receive(copy, 5);
      add(copy, 1);
    }

    var ten = asked(home);

    assertThat(quote(shopper.browser(), home, "ONLINE").required("lines")).hasSize(10);
    assertThat(ten).isEqualTo(one);
    @SuppressWarnings("unchecked")
    List<String> calls = (List<String>) one.get(1);
    assertThat(calls)
        .filteredOn(
            call ->
                List.of("addressOf", "linesOf", "versions", "available", "deliveryEstimate", "taxDetails").stream()
                    .anyMatch(call::endsWith))
        .containsExactly(
            "Shoppers.addressOf",
            "CartForOthers.linesOf",
            "Catalog.versions",
            "Inventory.available",
            "Inventory.deliveryEstimate",
            "SellerDetails.taxDetails");
  }

  /** How many queries one quote takes, and which services it asks what. */
  private List<Object> asked(String address) {
    var services = new ArrayList<String>();
    long queries =
        statements.causedBy(
            () ->
                services.addAll(
                    calls.causedBy(() -> assertThat(ask(shopper.browser(), address, "ONLINE").status()).isEqualTo(200))),
            "identity", "cart", "catalog", "media", "inventory", "invoice", "orders");
    return List.of(queries, services);
  }

  // Helpers.

  private void add(String sku, int quantity) {
    Answer answer = shopper.browser().post(Store.ITEMS, Map.of("sku", sku, "quantity", quantity));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  /** A new address in the book of whoever the browser belongs to. Returns its id. */
  private static String address(Browser browser, String state, String pincode) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", "Priya Sharma", "phone", "9876543210", "line1", "Flat 4B, Lotus Apartments"));
    form.putAll(Map.of("city", "Somewhere", "state", state, "pincode", pincode));
    Answer answer = browser.post("/api/v1/me/addresses", form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  private static Answer ask(Browser browser, String address, String paymentMethod) {
    return browser.post(QUOTE, Map.of("addressId", address, "paymentMethod", paymentMethod));
  }

  private static JsonNode quote(Browser browser, String address, String paymentMethod) {
    Answer answer = ask(browser, address, paymentMethod);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<Long> amounts(JsonNode node, String... fields) {
    return List.of(fields).stream().map(field -> node.required(field).asLong()).toList();
  }

  private static String withoutRequestId(String body) {
    return body.replaceAll("\"requestId\":\"[^\"]+\"", "");
  }

  /** What a quote could change: the lines of carts, the stock and its movements, and the reservations. */
  private List<Map<String, Object>> everything() {
    return database.queryForList(
        """
        SELECT 'line' AS kind, cast(sku_id AS text) AS what, quantity AS n, price_seen_paise AS paise FROM cart.cart_items
        UNION ALL SELECT 'stock', cast(sku_id AS text), on_hand + 1000 * reserved, NULL FROM inventory.stock
        UNION ALL SELECT 'movements', NULL, count(*), NULL FROM inventory.stock_movements
        UNION ALL SELECT 'reservations', NULL, count(*), NULL FROM inventory.stock_reservations
        UNION ALL SELECT 'carts', cast(changed_at AS text), 0, NULL FROM cart.carts
        ORDER BY 1, 2
        """);
  }
}
