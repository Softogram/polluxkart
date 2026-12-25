package com.polluxkart.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.cart.Store;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the tests of placing an order do as the checkout page does it, and read back from the tables. */
public final class Checkout {

  public static final String ORDERS = "/api/v1/orders";
  public static final String QUOTE = "/api/v1/checkout/quote";
  public static final JsonMapper JSON = new JsonMapper();

  private Checkout() {}

  public static void add(Browser shopper, String sku, int quantity) {
    Answer answer = shopper.post(Store.ITEMS, Map.of("sku", sku, "quantity", quantity));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  /** A new address in the book of whoever the browser belongs to. Returns its id. */
  public static String address(Browser browser, String state, String pincode) {
    Answer answer = browser.post("/api/v1/me/addresses", addressForm(state, pincode, "Flat 4B, Lotus Apartments"));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  public static Map<String, Object> addressForm(String state, String pincode, String line1) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", "Priya Sharma", "phone", "9876543210", "line1", line1));
    form.putAll(Map.of("landmark", "Next to the post office", "city", "Somewhere", "state", state));
    form.put("pincode", pincode);
    return form;
  }

  public static JsonNode quote(Browser shopper, String address, String paymentMethod) {
    Answer answer = shopper.post(QUOTE, Map.of("addressId", address, "paymentMethod", paymentMethod));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The quote with the code that the shopper typed into the field of the page. */
  public static JsonNode quote(Browser shopper, String address, String paymentMethod, String coupon) {
    Answer answer =
        shopper.post(QUOTE, Map.of("addressId", address, "paymentMethod", paymentMethod, "couponCode", coupon));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The total that the page shows. */
  public static long totalOf(Browser shopper, String address, String paymentMethod) {
    return quote(shopper, address, paymentMethod).required("totalPaise").asLong();
  }

  public static Map<String, Object> asked(String address, String paymentMethod, long totalPaise) {
    return Map.of("addressId", address, "paymentMethod", paymentMethod, "expectedTotalPaise", totalPaise);
  }

  public static Answer place(Browser shopper, String key, String address, String paymentMethod, long totalPaise) {
    return shopper.postOnce(ORDERS, key, asked(address, paymentMethod, totalPaise));
  }

  /** Places the order of a quote with a coupon, as the page sends it: the code as the shopper typed it. */
  public static Answer place(
      Browser shopper, String key, String address, String paymentMethod, long totalPaise, String coupon) {
    var asked = new HashMap<String, Object>(asked(address, paymentMethod, totalPaise));
    asked.put("couponCode", coupon);
    return shopper.postOnce(ORDERS, key, asked);
  }

  /** The answer of an order that was placed. */
  public static JsonNode placed(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body());
  }

  public static String withoutRequestId(String body) {
    return body.replaceAll("\"requestId\":\"[^\"]+\"", "");
  }

  /** The state of each attempt of a shopper, in the order they began. */
  public static List<String> attemptsOf(JdbcTemplate database, UUID shopper) {
    return database.queryForList(
        "SELECT state FROM orders.attempts WHERE user_id = ? ORDER BY started_at, order_id", String.class, shopper);
  }

  /** The id of the order with this number. */
  public static UUID idOf(JdbcTemplate database, String number) {
    return database.queryForObject("SELECT id FROM orders.orders WHERE number = ?", UUID.class, number);
  }

  /** On hand and held, such as "20 on hand, 2 held". */
  public static String stockOf(JdbcTemplate database, String sku) {
    return database.queryForObject(
        "SELECT on_hand || ' on hand, ' || reserved || ' held' FROM inventory.stock WHERE sku_id = ?::uuid",
        String.class,
        sku);
  }

  /** The status of the order's use of a coupon, or null when it took none. */
  static String couponUseOf(JdbcTemplate database, UUID order) {
    List<String> found =
        database.queryForList(
            "SELECT status FROM promotion.coupon_redemptions WHERE order_id = ?", String.class, order);
    return found.isEmpty() ? null : found.getFirst();
  }

  /** Each reservation of an order, as its status. */
  public static List<String> reservationsOf(JdbcTemplate database, UUID order) {
    return database.queryForList(
        "SELECT status FROM inventory.stock_reservations WHERE order_id = ? ORDER BY created_at",
        String.class,
        order);
  }

  /**
   * What placing an order could write besides its attempt, so that a refusal can be seen to write nothing: orders,
   * their lines and history, reservations, stock, the lines of carts, and the uses of coupons.
   */
  public static List<Map<String, Object>> everything(JdbcTemplate database) {
    return database.queryForList(
        """
        SELECT 'order' AS kind, cast(id AS text) AS what, status AS how FROM orders.orders
        UNION ALL SELECT 'line', cast(order_id AS text) || cast(position AS text), cast(quantity AS text)
                    FROM orders.order_items
        UNION ALL SELECT 'history', cast(order_id AS text), to_status FROM orders.order_status_history
        UNION ALL SELECT 'reservation', cast(id AS text), status FROM inventory.stock_reservations
        UNION ALL SELECT 'stock', cast(sku_id AS text), on_hand || ' ' || reserved FROM inventory.stock
        UNION ALL SELECT 'cart line', cast(sku_id AS text), cast(quantity AS text) FROM cart.cart_items
        UNION ALL SELECT 'coupon use', cast(order_id AS text), status FROM promotion.coupon_redemptions
        UNION ALL SELECT 'coupon', code, cast(uses AS text) FROM promotion.coupons
        ORDER BY 1, 2, 3
        """);
  }
}
