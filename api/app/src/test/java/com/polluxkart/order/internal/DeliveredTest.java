package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.append;
import static com.polluxkart.order.internal.Shipping.assertPacked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Delivering.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * An admin marks a shipped order delivered (#150), over the address of the admin's page of the order, with orders
 * placed through the checkout and shipped with a real parcel. What follows the move, the parcel marked and the email,
 * runs after it, so every check of it waits for the listeners. The ids are those of
 * docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
@IntegrationTest
class DeliveredTest {

  private static final List<String> SHIPPED_IN_CASH =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN");

  /** A day as the email writes it (#455). */
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private Delivering delivering;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    delivering = new Delivering(shop, people, port);
    cancelling = delivering.cancelling;
    shopper = cancelling.shopper();
    admin = delivering.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    delivering.tidyUp();
  }

  /**
   * D1: a shipped order in cash is delivered: one move by the admin with its audit entry, its parcel delivered at the
   * move's moment, one email with the day given, today in India (#455), and its cash still to come.
   */
  @Test
  void anAdminMarksAShippedOrderInCashDelivered() {
    Placed order = delivering.shippedInCash(shopper);

    JsonNode delivered = assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);

    Instant at = Instant.parse(delivered.required("deliveredAt").asString());
    LocalDate on = LocalDate.parse(delivered.required("deliveredOn").asString());
    assertThat(on).isEqualTo(DeliveryDays.dayOf(at));
    assertThat(delivering.deliveredOnOf(order)).isEqualTo(on);
    Facts facts = delivering.factsOf(order);
    assertThat(facts)
        .isEqualTo(
            new Facts(
                "DELIVERED",
                "COD_PENDING",
                append(SHIPPED_IN_CASH, "SHIPPED DELIVERED ADMIN"),
                List.of("DELIVERED " + micros(at)),
                1,
                List.of(),
                0));
    assertThat(delivering.deliveredAtOf(order)).isEqualTo(at);
    assertThat(delivering.parcelDeliveredAtOf(order)).isEqualTo(at);
    Map<String, Object> row =
        database.queryForMap(
            "SELECT id, actor_id, note FROM orders.order_status_history WHERE order_id = ? AND to_status = 'DELIVERED'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("note")).isNull();
    UUID move = (UUID) row.get("id");
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    "SELECT count(*) = 1 FROM audit.audit_log WHERE id = ?", Boolean.class, move));
    assertThat(cancelling.auditOf(move))
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.id())
        .containsEntry("action", "ORDER_STATUS_CHANGED")
        .containsEntry("subject", order.number());
    OutgoingEmail email = delivering.emailOf(order);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " was delivered");
    assertThat(email.text())
        .startsWith("Your order " + order.number() + " was delivered on " + DAY.format(on) + ".\n\n")
        .contains("/account/orders/" + order.number());
    JsonNode read = delivering.adminRead(order);
    assertThat(read.required("status").asString()).isEqualTo("DELIVERED");
    assertThat(read.required("mayRecordCash").asBoolean()).as("its cash may be recorded now").isTrue();
    assertThat(read.required("cashCollection").isNull()).isTrue();
    assertThat(cancelling.published("order.parcel_delivered", order)).isOne();
    assertThat(cancelling.published("order.order_delivered_email", order)).isOne();
  }

  /** D2: an order paid online is delivered the same way, and has no cash to record. */
  @Test
  void anAdminMarksAShippedOrderPaidOnlineDelivered() {
    Paid paid = delivering.shippedAndPaid(shopper);
    Placed order = paid.order();

    JsonNode delivered = assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);

    Instant at = Instant.parse(delivered.required("deliveredAt").asString());
    Facts facts = delivering.factsOf(order);
    assertThat(facts.status()).isEqualTo("DELIVERED");
    assertThat(facts.payment()).isEqualTo("CAPTURED");
    assertThat(facts.parcels()).containsExactly("DELIVERED " + micros(at));
    assertThat(facts.emails()).isOne();
    assertThat(facts.collections()).isEmpty();
    JsonNode read = delivering.adminRead(order);
    assertThat(read.required("mayRecordCash").asBoolean()).isFalse();
    assertThat(read.required("cashCollection").isNull()).isTrue();
  }

  /**
   * D3: an admin marks delivered only from SHIPPED, and the table says so before anything of the order is read. The
   * move from RETURN_REQUESTED declines a return, which is #151's. A number that no order has is refused the same.
   */
  @Test
  void anAdminMarksDeliveredOnlyFromShipped() {
    Placed order = delivering.shippedInCash(shopper);
    Facts shipped = delivering.factsOf(order);

    for (String from :
        List.of(
            "PENDING_PAYMENT",
            "CONFIRMED",
            "PACKED",
            "DELIVERED",
            "RTO",
            "RETURN_REQUESTED",
            "RETURNED",
            "REPLACEMENT_DUE",
            "REPLACEMENT_SHIPPED",
            "REPLACED",
            "CANCELLED")) {
      assertThat(
              statements.causedBy(
                  () -> assertRefused(deliver(order, from), 409, "illegal_transition"), "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    assertRefused(
        Delivering.deliver(admin, "PK0001-99999", "PACKED", UUID.randomUUID().toString()), 409, "illegal_transition");
    assertThat(delivering.factsOf(order)).isEqualTo(shipped);
  }

  /** D4: an order that is not shipped any more, or not yet, is not delivered from the status that the page showed. */
  @Test
  void anOrderThatIsNotShippedIsNotDelivered() {
    Placed packed = delivering.shipping.packedInCash(shopper);
    Facts before = delivering.factsOf(packed);

    assertRefused(delivering.deliver(packed, UUID.randomUUID()), 409, "order_status_changed");

    assertThat(delivering.factsOf(packed)).isEqualTo(before);
  }

  /**
   * D5: a body without its status, with an unknown one, or a request without a key is a field error. F1 of #455: so
   * is a body without the day of delivery, or with one that is no day.
   */
  @Test
  void aRequestWithoutItsStatusOrItsKeyChangesNothing() {
    Placed order = delivering.shippedInCash(shopper);
    Facts before = delivering.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/delivery";
    Browser browser = admin.browser();

    List<Answer> answers =
        List.of(
            Delivering.deliver(admin, order.number(), null, UUID.randomUUID().toString()),
            Delivering.deliver(admin, order.number(), "ARRIVED", UUID.randomUUID().toString()),
            browser.post(path, Map.of("from", "SHIPPED", "deliveredOn", Delivering.today().toString())),
            browser.postOnce(
                path, "not-a-key", Map.of("from", "SHIPPED", "deliveredOn", Delivering.today().toString())),
            Delivering.deliver(admin, order.number(), "SHIPPED", null, UUID.randomUUID().toString()),
            Delivering.deliver(admin, order.number(), "SHIPPED", "2027-02-30", UUID.randomUUID().toString()),
            Delivering.deliver(admin, order.number(), "SHIPPED", "today", UUID.randomUUID().toString()),
            Delivering.deliver(
                admin, order.number(), "SHIPPED", Instant.now().toString(), UUID.randomUUID().toString()));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(answers.getFirst().body()).contains("from");
    assertThat(answers.get(4).body()).contains("deliveredOn");
    assertThat(delivering.factsOf(order)).isEqualTo(before);
  }

  /** D6: a number that no order has. */
  @Test
  void anOrderThatDoesNotExistIsNotFound() {
    assertRefused(
        Delivering.deliver(admin, "PK0001-99999", "SHIPPED", UUID.randomUUID().toString()), 404, "order_not_found");
  }

  /** D7: only an admin who entered the code marks an order delivered. */
  @Test
  void onlyAnAdminWithTheCodeMarksDelivered() {
    Placed order = delivering.shippedInCash(shopper);
    Facts before = delivering.factsOf(order);
    String key = UUID.randomUUID().toString();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Delivering.deliver(who, order.number(), "SHIPPED", key).status()).isEqualTo(403);
    }
    assertThat(
            new Browser(port)
                .postOnce("/api/v1/admin/orders/" + order.number() + "/delivery", key, Map.of("from", "SHIPPED"))
                .status())
        .isEqualTo(401);
    assertThat(delivering.factsOf(order)).isEqualTo(before);
  }

  /** D8: the same press again gets the first answer and changes nothing; the key of another move is refused. */
  @Test
  void aDeliveryRepeatedGetsItsFirstAnswer() {
    Placed order = cancelling.inCash(shopper);
    UUID packing = UUID.randomUUID();
    assertPacked(delivering.shipping.pack(order, "CONFIRMED", packing), order);
    Shipping.assertShipped(
        delivering.shipping.ship(order, delivering.courier, "AWB-D8-" + order.number(), UUID.randomUUID()), order);
    assertRefused(delivering.deliver(order, packing), 400, "move_key_reused");
    UUID key = UUID.randomUUID();
    JsonNode first = assertDelivered(delivering.deliver(order, key), order);
    Facts delivered = delivering.factsOf(order);

    JsonNode again = assertDelivered(delivering.deliver(order, key), order);

    assertThat(again).isEqualTo(first);
    assertThat(delivering.factsOf(order)).isEqualTo(delivered);
    assertThat(delivered.moves()).isEqualTo(append(SHIPPED_IN_CASH, "SHIPPED DELIVERED ADMIN"));
    assertThat(delivered.emails()).isOne();
    assertRefused(delivering.deliver(order, packing), 400, "move_key_reused");
  }

  /**
   * D9: the admin's answer offers the delivery while the order is shipped, and once it was delivered only to record a
   * return asked for, within its window (#151).
   */
  @Test
  void theAdminsAnswerFollowsTheDelivery() {
    Placed order = delivering.shippedInCash(shopper);
    assertThat(delivering.movesOf(order)).containsExactly("DELIVERED", "RTO");
    assertThat(delivering.adminRead(order).required("mayRecordCash").asBoolean()).as("not delivered yet").isFalse();

    assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);

    assertThat(delivering.movesOf(order)).as("an admin records a return asked for (#151)").containsExactly("RETURN_REQUESTED");
  }

  /** D10: the shopper's own order is delivered, with the move in its history. */
  @Test
  void theShopperSeesTheOrderDelivered() {
    Placed order = delivering.shippedInCash(shopper);

    JsonNode delivered = assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);

    JsonNode read = Cancelling.read(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("DELIVERED");
    JsonNode last = read.required("history").get(read.required("history").size() - 1);
    assertThat(last.required("to").asString()).isEqualTo("DELIVERED");
    assertThat(Instant.parse(last.required("at").asString()))
        .isEqualTo(Instant.parse(delivered.required("deliveredAt").asString()));
    assertThat(last.required("deliveredOn").asString())
        .as("the day given, #455")
        .isEqualTo(delivered.required("deliveredOn").asString());
    assertThat(read.required("history").get(0).required("deliveredOn").isNull()).as("no other move has a day").isTrue();
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo("AWB-" + order.number());
  }

  /**
   * F1: the parcel's listener meets a shipping service that answers as if its database went away. The order stays
   * delivered and the parcel on its way, and the next try marks it at the move's moment. The move is written here as
   * its history row alone, so that only the listeners of this test get its event, on the test's own thread.
   */
  @Test
  void aParcelWhoseMarkFailedIsMarkedWhenItIsTriedAgain() {
    Placed order = delivering.shippedInCash(shopper);
    OrderDelivered event = deliveredQuietly(order);
    ShippingApi real = shop.getBean(ShippingApi.class);
    ShippingApi away =
        (ShippingApi)
            Proxy.newProxyInstance(
                ShippingApi.class.getClassLoader(),
                new Class<?>[] {ShippingApi.class},
                (self, method, arguments) -> {
                  if (method.getName().equals("markDelivered")) {
                    throw new DataAccessResourceFailureException("the database went away");
                  }
                  try {
                    return method.invoke(real, arguments);
                  } catch (InvocationTargetException failed) {
                    throw failed.getCause();
                  }
                });

    assertThatThrownBy(() -> listeners(away).markParcel(event))
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(delivering.factsOf(order).status()).isEqualTo("DELIVERED");
    assertThat(delivering.parcelDeliveredAtOf(order)).as("on its way until it is tried again").isNull();

    listeners(real).markParcel(event);

    assertThat(delivering.parcelDeliveredAtOf(order)).isEqualTo(event.at());
  }

  /** F2: both listeners get the event twice: the parcel keeps the first moment, and one email is written. */
  @Test
  void aDeliveryWhoseEventComesTwiceMarksOnceAndWritesOneEmail() {
    Placed order = delivering.shippedInCash(shopper);
    JsonNode delivered = assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);
    Instant at = Instant.parse(delivered.required("deliveredAt").asString());
    LocalDate on = LocalDate.parse(delivered.required("deliveredOn").asString());
    Facts once = delivering.factsOf(order);
    var event = new OrderDelivered(order.id(), order.number(), shopper.id(), at, on);
    var later = new OrderDelivered(order.id(), order.number(), shopper.id(), at.plusSeconds(3600), on);
    DeliveredOrders listeners = listeners(shop.getBean(ShippingApi.class));

    listeners.markParcel(event);
    listeners.markParcel(later);
    listeners.tell(event);
    listeners.tell(later);

    assertThat(delivering.factsOf(order)).isEqualTo(once);
    assertThat(delivering.parcelDeliveredAtOf(order)).isEqualTo(at);
    assertThat(once.emails()).isOne();
  }

  /** F3: the parcel's listener gets an order that has no parcel, which only a mistake of the code sends. */
  @Test
  void anOrderWithoutAParcelIsAMistake() {
    OrderWalk walk = new OrderWalk(database, transactions, states);
    Placed order = walk.at(OrderStatus.DELIVERED, true, shopper.id(), Cancelling.ADMIN);
    var event = new OrderDelivered(order.id(), order.number(), order.shopper(), Instant.now(), Delivering.today());

    assertThatThrownBy(() -> listeners(shop.getBean(ShippingApi.class)).markParcel(event))
        .isInstanceOf(IllegalStateException.class);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM shipping.shipments WHERE order_id = ?", Integer.class, order.id().value()))
        .isZero();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private Answer deliver(Placed order, String from) {
    return Delivering.deliver(admin, order.number(), from, UUID.randomUUID().toString());
  }

  /** The listeners of a delivery, with this shipping, called here on the test's own thread. */
  private DeliveredOrders listeners(ShippingApi shipping) {
    return new DeliveredOrders(
        shop.getBean(OrderBook.class),
        shop.getBean(ShipRequests.class),
        shipping,
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class));
  }

  /** The order's move to DELIVERED, written as a row of its history alone, and the event that it would publish. */
  private OrderDelivered deliveredQuietly(Placed order) {
    new OrderWalk(database, transactions, states).deliverQuietly(order, Cancelling.ADMIN);
    Instant at = delivering.deliveredAtOf(order);
    return new OrderDelivered(order.id(), order.number(), shopper.id(), at, delivering.deliveredOnOf(order));
  }

  private String emailOf(Shopper who) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, who.person().id());
  }

  private static String micros(Instant at) {
    return Long.toString(at.getEpochSecond() * 1_000_000 + at.getNano() / 1_000);
  }
}
