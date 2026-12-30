package com.polluxkart.order;

import static com.polluxkart.order.Checkout.JSON;
import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static com.polluxkart.order.Checkout.withoutRequestId;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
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

/**
 * Reading one order as the confirmation page reads it: the shopper who placed it, through every filter, gets it as it
 * was saved, and nobody else learns that it exists. The ids are those of the test plan,
 * docs/design/test/issue-135-order-confirmation.md.
 */
@IntegrationTest
class OrderConfirmationTest {

  /** Pincodes that no other test uses: 380000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(380_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private Statements statements;

  private Store store;
  private String black;
  private String blue;
  private String cover;
  private Person shopper;
  private Browser browser;
  private String lucknow;

  @BeforeEach
  void aShopThatDeliversInCashAndAShopper() {
    asANewShopHasIt();
    store = new Store(people.admin(port).browser(), database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    cover = store.cover("Clear Case");
    for (String sku : List.of(black, blue, cover)) {
      store.receive(sku, 20);
    }
    shopper = people.shopper(port);
    browser = shopper.browser();
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
    Areas.asANewShopHasThem(database);
  }

  /** C1: the shopper reads the order they just placed in cash. */
  @Test
  void theShopperReadsTheirOrderAsItWasSaved() {
    // Above the ₹50,000 of a new shop, and below ₹2 lakh for its two open orders.
    database.update("UPDATE orders.cash_rule SET most_total_paise = 9999999");
    add(browser, cover, 1);
    add(browser, black, 2);
    String number = placedBy(browser, "CASH_ON_DELIVERY");

    JsonNode order = read(browser, number);

    assertThat(order.propertyNames())
        .containsExactly(
            "number", "placedAt", "status", "paymentMethod", "paymentStatus", "lines", "units", "goodsPaise",
            "discountPaise", "deliveryFeePaise", "cashFeePaise", "totalPaise", "supply", "cgstPaise", "sgstPaise",
            "igstPaise", "deliverTo", "fewestDays", "mostDays", "history", "payNow", "payBefore",
            "cancellable",
            "invoiceNumber",
            "creditNoteNumber",
            "challanNumber",
            "shipment",
            "replacementShipment",
            "returnLastDay");
    // Nothing left the shop yet (#149), so nothing may be returned yet (#151), and nothing replaced (#435).
    assertThat(order.required("shipment").isNull()).isTrue();
    assertThat(order.required("challanNumber").isNull()).isTrue();
    assertThat(order.required("replacementShipment").isNull()).isTrue();
    assertThat(order.required("returnLastDay").isNull()).isTrue();
    Map<String, Object> saved =
        database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", idOf(database, number));
    assertThat(order.required("number").asString()).isEqualTo(number);
    assertThat(order.required("placedAt").asString())
        .isEqualTo(((java.sql.Timestamp) saved.get("placed_at")).toInstant().toString());
    assertThat(order.required("status").asString()).isEqualTo("CONFIRMED");
    assertThat(order.required("paymentMethod").asString()).isEqualTo("CASH_ON_DELIVERY");
    assertThat(order.required("paymentStatus").asString()).isEqualTo(saved.get("payment_status"));
    assertThat(order.required("units").asInt()).isEqualTo(3);
    for (String[] field :
        new String[][] {
          {"goodsPaise", "goods_paise"}, {"discountPaise", "discount_paise"},
          {"deliveryFeePaise", "delivery_fee_paise"}, {"cashFeePaise", "cash_fee_paise"},
          {"totalPaise", "total_paise"}, {"cgstPaise", "cgst_paise"}, {"sgstPaise", "sgst_paise"},
          {"igstPaise", "igst_paise"}
        }) {
      assertThat(order.required(field[0]).asLong()).as(field[0]).isEqualTo(saved.get(field[1]));
    }
    assertThat(order.required("totalPaise").asLong()).isEqualTo(8_999_700L);
    assertThat(order.required("cgstPaise").asLong()).isPositive();
    assertThat(order.required("igstPaise").asLong()).isZero();
    assertThat(order.required("supply").asString()).isEqualTo("WITHIN_STATE");
    assertThat(order.required("fewestDays").asInt()).isEqualTo(2);
    assertThat(order.required("mostDays").asInt()).isEqualTo(4);
    // C10 of #141: a cash order never waits for a payment online.
    assertThat(order.required("payNow").asString()).isEqualTo("NOT_WAITING");
    assertThat(order.required("payBefore").isNull()).isTrue();
    assertThat(JSON.writeValueAsString(order.required("deliverTo")))
        .isEqualTo(
            "{\"name\":\"Priya Sharma\",\"phone\":\"9876543210\",\"line1\":\"Flat 4B, Lotus Apartments\","
                + "\"line2\":null,\"landmark\":\"Next to the post office\",\"city\":\"Somewhere\","
                + "\"state\":\"UTTAR_PRADESH\",\"pincode\":\""
                + lucknow
                + "\",\"district\":\"Lucknow\"}");
    JsonNode lines = order.required("lines");
    assertThat(lines).hasSize(2);
    JsonNode first = lines.get(0);
    assertThat(first.propertyNames())
        .containsExactly("name", "brand", "choices", "picture", "quantity", "unitPricePaise", "amountPaise");
    assertThat(first.required("name").asString()).isEqualTo("Galaxy A56");
    assertThat(first.required("choices").asString()).isEqualTo("Black");
    assertThat(first.required("quantity").asInt()).isEqualTo(2);
    assertThat(first.required("unitPricePaise").asLong()).isEqualTo(2_999_900L);
    assertThat(first.required("amountPaise").asLong()).isEqualTo(5_999_800L);
    assertThat(first.required("picture").required("alt").asString()).isEqualTo("Galaxy A56, the box");
    assertThat(first.required("picture").required("files")).isNotEmpty();
    assertThat(lines.get(1).required("name").asString()).isEqualTo("Clear Case");
    assertThat(lines.get(1).required("choices").asString()).isEmpty();
    assertThat(lines.get(1).required("amountPaise").asLong()).isEqualTo(2_999_900L);
  }

  /** C2: a fee for cash is its own amount, and the total holds it. */
  @Test
  void aFeeForCashStandsOnItsOwn() {
    database.update("UPDATE orders.cash_rule SET fee_paise = 4900");
    add(browser, black, 1);

    String number = placedBy(browser, "CASH_ON_DELIVERY");

    JsonNode order = read(browser, number);

    assertThat(order.required("cashFeePaise").asLong()).isEqualTo(4_900L);
    // The fee's tax is odd, so the CGST and the SGST differ by a paisa, and each must be its own.
    Map<String, Object> saved =
        database.queryForMap("SELECT cgst_paise, sgst_paise FROM orders.orders WHERE number = ?", number);
    assertThat(saved.get("cgst_paise")).isNotEqualTo(saved.get("sgst_paise"));
    assertThat(order.required("cgstPaise").asLong()).isEqualTo(saved.get("cgst_paise"));
    assertThat(order.required("sgstPaise").asLong()).isEqualTo(saved.get("sgst_paise"));
    assertThat(order.required("goodsPaise").asLong()).isEqualTo(2_999_900L);
    assertThat(order.required("totalPaise").asLong()).isEqualTo(3_004_800L);
  }

  /** C3: an order paid online waits for its payment, with no fee for cash. */
  @Test
  void anOrderPaidOnlineWaitsForItsPayment() {
    database.update("UPDATE orders.cash_rule SET fee_paise = 4900");
    add(browser, black, 1);

    JsonNode order = read(browser, placedBy(browser, "ONLINE"));

    assertThat(order.required("status").asString()).isEqualTo("PENDING_PAYMENT");
    assertThat(order.required("paymentMethod").asString()).isEqualTo("ONLINE");
    assertThat(order.required("cashFeePaise").asLong()).isZero();
    assertThat(order.required("totalPaise").asLong()).isEqualTo(2_999_900L);
  }

  /** C4, C6: another shopper's number answers exactly as a number that no order has. */
  @Test
  void anotherShoppersOrderDoesNotExistForThem() {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");
    Browser stranger = people.shopper(port).browser();

    Answer theirs = stranger.get("/api/v1/orders/" + number);
    Answer none = stranger.get("/api/v1/orders/PK0001-99999");
    Answer nonsense = stranger.get("/api/v1/orders/abc");

    for (Answer answer : List.of(theirs, none, nonsense)) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(404);
      assertThat(JSON.readTree(answer.body()).required("code").asString()).isEqualTo("order_not_found");
    }
    assertThat(withoutRequestId(theirs.body())).isEqualTo(withoutRequestId(none.body()));
    assertThat(theirs.body()).doesNotContain(number, "Priya", "Lotus", "Galaxy", lucknow);
    assertThat(read(browser, number).required("number").asString())
        .as("the shopper who placed it still reads it")
        .isEqualTo(number);
  }

  /** C5: nobody signed in. */
  @Test
  void somebodySignedOutIsAskedToSignIn() {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");

    Answer answer = new Browser(port).get("/api/v1/orders/" + number);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(JSON.readTree(answer.body()).required("code").asString()).isEqualTo("unauthenticated");
    assertThat(answer.body()).doesNotContain(number, "Priya");
  }

  /** C7: what was bought stays as it was bought. */
  @Test
  void aRenamedProductStaysAsItWasBought() {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");

    store.rename(store.productOf(black, database), "Galaxy A56 5G");

    assertThat(read(browser, number).required("lines").get(0).required("name").asString()).isEqualTo("Galaxy A56");
  }

  /**
   * C8: three queries of orders, the order, its lines and its history, however many lines the order has (#136), and
   * one of payment for an order that waits for its payment online (#141).
   */
  @Test
  void anOrderIsReadWithThreeQueriesWhateverItHolds() {
    add(browser, black, 1);
    String one = placedBy(browser, "CASH_ON_DELIVERY");
    add(browser, black, 1);
    add(browser, blue, 2);
    add(browser, cover, 3);
    String three = placedBy(browser, "ONLINE");

    long ofOne = statements.causedBy(() -> read(browser, one), "orders");
    long ofThree = statements.causedBy(() -> read(browser, three), "orders");

    assertThat(read(browser, three).required("lines")).hasSize(3);
    assertThat(ofOne).isEqualTo(3);
    assertThat(ofThree).isEqualTo(3);
    assertThat(statements.causedBy(() -> read(browser, three), "catalog", "inventory", "cart", "media"))
        .as("the order keeps everything that it shows")
        .isZero();
    // V8 of #141: payment is asked whether "Pay now" would start a payment only of the order that waits for one.
    assertThat(statements.causedBy(() -> read(browser, three), "payment")).isEqualTo(1);
    assertThat(statements.causedBy(() -> read(browser, one), "payment")).isZero();
  }

  /** Places the cart to a new address in Lucknow, and returns the order's number. */
  private String placedBy(Browser shopper, String paymentMethod) {
    String home = address(shopper, "UTTAR_PRADESH", lucknow);
    long total = totalOf(shopper, home, paymentMethod);
    return placed(place(shopper, UUID.randomUUID().toString(), home, paymentMethod, total))
        .required("number")
        .asString();
  }

  private static JsonNode read(Browser shopper, String number) {
    Answer answer = shopper.get("/api/v1/orders/" + number);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }
}
