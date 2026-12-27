package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shoppers who pay their orders in Razorpay's window, for the tests of checking a payment (#139): an order that waits
 * and holds real stock, its attempt at the stand-in, the payment there, and the report that the page sends the shop.
 */
final class Paying {

  private static final JsonMapper JSON = new JsonMapper();

  /** What every order of {@link OrderWalk} costs. */
  static final long TOTAL = 2_999_900L;

  /** What Razorpay's window hands to the page. */
  record Report(String payment, String signature) {}

  /** One version with stock for every order of these tests. */
  private static String sku;

  final OrderWalk walk;
  private final JdbcTemplate database;
  private final InventoryApi inventory;

  Paying(ApplicationContext shop, People people, int port) {
    this.database = shop.getBean(JdbcTemplate.class);
    this.inventory = shop.getBean(InventoryApi.class);
    this.walk =
        new OrderWalk(database, shop.getBean(PlatformTransactionManager.class), shop.getBean(OrderStates.class));
    if (sku == null) {
      Store store = new Store(people.admin(port).browser(), database);
      String made = store.phone("Galaxy A56").get(0);
      store.receive(made, 1000);
      sku = made;
    }
  }

  /** An order of this shopper that waits for its payment, and holds one unit. */
  Placed waiting(Person shopper) {
    return waitingSince(shopper, Instant.now().truncatedTo(ChronoUnit.MILLIS));
  }

  /** The same, placed at this moment (#142). */
  Placed waitingSince(Person shopper, Instant placedAt) {
    UUID id = UUID.randomUUID();
    Reservation held =
        inventory.reserve(
            new ReserveStock(
                UUID.randomUUID(),
                new OrderId(id),
                List.of(new ReserveStock.Line(new SkuId(UUID.fromString(sku)), 1)),
                30));
    return walk.placedHoldingAt(
        new UserId(shopper.id()), id, Objects.requireNonNull(held.id()).value(), UUID.fromString(sku), placedAt);
  }

  /** The Razorpay order of the order's next attempt, as the page asks for one. */
  String begin(Person shopper, Placed order) {
    Answer answer = pay(shopper.browser(), order.number(), UUID.randomUUID().toString());
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("razorpayOrderId").asString();
  }

  /** The shopper pays in the window, and the window reports it. */
  static Report paid(String razorpayOrder, Map<String, ?> choice) {
    JsonNode checkout = RazorpayStandIn.pay(razorpayOrder, choice).required("checkout");
    return new Report(
        checkout.required("razorpay_payment_id").asString(), checkout.required("razorpay_signature").asString());
  }

  static Report paid(String razorpayOrder) {
    return paid(razorpayOrder, Map.of("outcome", "captured"));
  }

  /** The page sends the report to the shop. */
  static Answer check(Browser browser, String number, Report report) {
    return browser.post(
        "/api/v1/orders/" + number + "/payments/verify",
        Map.of("razorpayPaymentId", report.payment(), "razorpaySignature", report.signature()));
  }

  static Answer check(Person shopper, Placed order, Report report) {
    return check(shopper.browser(), order.number(), report);
  }

  /** The shop says that the order is paid. */
  static void assertPaid(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"state\":\"PAID\"}");
  }

  static void assertRefused(Answer answer, int status, String code) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    assertThat(answer.code()).isEqualTo(code);
  }

  /**
   * Everything of an order that a payment could change.
   *
   * @param stock where the order's reservation stands
   * @param moves each row of its history, as "from to mover"
   * @param confirmed how often it was announced as confirmed: the event as its email's listener got it
   * @param emails "We have your payment" in the outbox
   */
  record Facts(
      String status, String payment, long version, String stock, List<String> moves, int confirmed, int emails) {}

  static final Facts WAITING =
      new Facts(
          "PENDING_PAYMENT", "AWAITING", 0, "ACTIVE", List.of("- PENDING_PAYMENT SHOPPER"), 0, 0);

  static final Facts CONFIRMED =
      new Facts(
          "CONFIRMED",
          "CAPTURED",
          1,
          "COMMITTED",
          List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM"),
          1,
          1);

  /**
   * The order as it stands, once every listener is done: payment's, which settles Razorpay's messages (#140), and the
   * order's, which they wake.
   */
  Facts factsOf(Placed order) {
    return factsOf(order.id().value());
  }

  Facts factsOf(UUID order) {
    awaitListeners();
    Map<String, Object> row = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", order);
    return new Facts(
        (String) row.get("status"),
        (String) row.get("payment_status"),
        ((Number) row.get("version")).longValue(),
        database.queryForObject(
            "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, row.get("reservation_id")),
        database.queryForList(
            """
            SELECT coalesce(from_status, '-') || ' ' || to_status || ' ' || actor FROM orders.order_status_history
             WHERE order_id = ? ORDER BY at, id
            """,
            String.class,
            order),
        events("order.payment_confirmed_email", order),
        database.queryForObject(
            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
            Integer.class,
            "order.payment_confirmed/" + order));
  }

  /** How often it was announced that money was taken for the order. */
  int capturesOf(Placed order) {
    return events("order.confirm_paid_order", order.id().value());
  }

  private int events(String listener, UUID order) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        Integer.class,
        listener,
        "%" + order + "%");
  }

  Map<String, Object> attemptOf(Placed order, int attempt) {
    return database.queryForMap(
        "SELECT * FROM payment.payments WHERE order_id = ? AND attempt = ?", order.id().value(), attempt);
  }

  int attemptsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM payment.payments WHERE order_id = ?", Integer.class, order.id().value());
  }

  /** One look at both, so that payment's listener that is done has handed its event to the order's already. */
  void awaitListeners() {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE (listener_id LIKE 'order.%' OR listener_id LIKE 'payment.%')
                       AND status NOT IN ('COMPLETED', 'FAILED', 'ABANDONED')
                    """,
                    Boolean.class));
  }
}
