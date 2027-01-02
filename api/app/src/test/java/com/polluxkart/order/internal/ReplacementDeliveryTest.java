package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.ShippingReplacements.assertDelivered;
import static com.polluxkart.order.internal.ShippingReplacements.assertShipped;
import static com.polluxkart.order.internal.ShippingReplacements.shopperRead;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.ShippingReplacements.Facts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.ShippingApi;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * An admin marks the replacement of an order delivered (#435), over the address of the admin's page of the order: the
 * order moves to REPLACED, the replacement's parcel is marked delivered at the move's moment, the sale's stays as it
 * was, and the shopper is told. The ids are those of docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
class ReplacementDeliveryTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private Clock clock;

  private ShippingReplacements shipping;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    shipping = new ShippingReplacements(shop, people, port);
    shopper = shipping.cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    shipping.tidyUp();
  }

  /**
   * D1: the order moves to REPLACED by the admin, the replacement's parcel is delivered at the move's moment, the
   * sale's keeps its own moment, nothing more can be done to the order, and one email says when it arrived. A repeat of
   * the listener changes nothing.
   */
  @Test
  void aDeliveredReplacementEndsTheOrder() {
    Placed order = shipping.dueAndPaid(shopper).order();
    shipping.shipped(order);
    Instant saleArrived = deliveredAtOf(order, "AWB-" + order.number());
    UUID key = UUID.randomUUID();

    JsonNode answer = assertDelivered(shipping.deliver(order, key), order);

    Instant at = Instant.parse(answer.required("deliveredAt").asString());
    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACED");
    assertThat(facts.payment()).isEqualTo("CAPTURED");
    assertThat(facts.moves()).last().isEqualTo("REPLACEMENT_SHIPPED REPLACED ADMIN");
    assertThat(facts.parcels())
        .containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-" + order.number() + " DELIVERED");
    assertThat(facts.replacedEmails()).isOne();
    assertThat(facts.creditNotes()).isZero();
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).isEqualTo(at);
    assertThat(deliveredAtOf(order, "AWB-" + order.number())).as("the sale's parcel").isEqualTo(saleArrived);
    Map<String, Object> row =
        database.queryForMap(
            "SELECT actor_id, move_key FROM orders.order_status_history WHERE order_id = ? AND to_status = 'REPLACED'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(shipping.admin.id());
    assertThat(row.get("move_key")).isEqualTo(key);
    JsonNode read = shipping.adminRead(order);
    assertThat(read.required("status").asString()).isEqualTo("REPLACED");
    assertThat(read.required("allowedMoves").size()).isZero();
    assertThat(read.required("challanNumber").asString()).isEqualTo(facts.challans().getFirst());
    assertThat(shopperRead(shopper, order).required("status").asString()).isEqualTo("REPLACED");
    OutgoingEmail email = shipping.replacedEmailOf(order);
    assertThat(email.subject()).isEqualTo("The replacement for order " + order.number() + " was delivered");
    assertThat(email.text()).contains("The replacement for your order " + order.number() + " was delivered on ");

    LocalDate on = LocalDate.parse(answer.required("deliveredOn").asString());
    listeners().markParcel(new OrderReplaced(order.id(), order.number(), shopper.id(), at.plusSeconds(3600), on));
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).as("a repeat changes nothing").isEqualTo(at);

    // The email says the day that the admin gave (#455), not the day of the move or of its listener.
    Placed other = shipping.dueAndPaid(shopper).order();
    shipping.shipped(other);
    listeners()
        .tell(
            new OrderReplaced(
                other.id(), other.number(), shopper.id(), Instant.now(), LocalDate.parse("2026-12-29")));
    assertThat(shipping.replacedEmailOf(other).text()).contains("was delivered on 29 December 2026.\n");
  }

  /**
   * D2: the same key again answers the same; the key that shipped the replacement is the key of another move, and a new
   * key finds the order delivered already.
   */
  @Test
  void theSamePressAgainDeliversNothingMore() {
    Placed order = shipping.dueInCash(shopper);
    UUID shippedWith = UUID.randomUUID();
    assertShipped(shipping.ship(order, "AGAIN-" + order.number(), shippedWith), order);
    assertRefused(shipping.deliver(order, shippedWith), 400, "move_key_reused");
    UUID key = UUID.randomUUID();
    JsonNode first = assertDelivered(shipping.deliver(order, key), order);
    Facts after = shipping.factsOf(order);

    JsonNode again = assertDelivered(shipping.deliver(order, key), order);

    assertThat(again).isEqualTo(first);
    assertThat(shipping.factsOf(order)).isEqualTo(after);
    for (String listener : List.of("order.replacement_parcel_delivered", "order.replaced_email")) {
      assertThat(shipping.cancelling.published(listener, order)).as(listener).isOne();
    }
    assertRefused(shipping.deliver(order, UUID.randomUUID()), 409, "order_status_changed");
    assertThat(shipping.factsOf(order)).isEqualTo(after);
  }

  /**
   * D3: a status other than REPLACEMENT_SHIPPED is refused before anything is read, and an order whose replacement has
   * not left is not delivered from the status that the page showed.
   */
  @Test
  void aReplacementIsDeliveredOnlyOnceItLeft() {
    Placed due = shipping.dueInCash(shopper);
    for (String from :
        List.of("SHIPPED", "DELIVERED", "RETURN_REQUESTED", "RETURNED", "REPLACEMENT_DUE", "REPLACED", "CANCELLED")) {
      assertRefused(
          ShippingReplacements.deliver(shipping.admin, due.number(), from, UUID.randomUUID().toString()),
          409,
          "illegal_transition");
    }
    assertRefused(
        ShippingReplacements.deliver(shipping.admin, due.number(), null, UUID.randomUUID().toString()),
        400,
        "validation_failed");
    // Before anything is read: a number that no order has, asked with another status, is refused for its status.
    assertRefused(
        ShippingReplacements.deliver(shipping.admin, "PK2612-99999", "SHIPPED", UUID.randomUUID().toString()),
        409,
        "illegal_transition");
    Facts before = shipping.factsOf(due);

    assertRefused(shipping.deliver(due, UUID.randomUUID()), 409, "order_status_changed");
    assertRefused(
        ShippingReplacements.deliver(
            shipping.admin, "PK2612-99999", "REPLACEMENT_SHIPPED", UUID.randomUUID().toString()),
        404,
        "order_not_found");

    assertThat(shipping.factsOf(due)).isEqualTo(before);
  }

  /**
   * D4: a late repeat of the sale's listener of a delivery, after the replacement left, marks the sale's parcel again
   * and leaves the replacement's on its way.
   */
  @Test
  void aLateRepeatOfTheSalesDeliveryLeavesTheReplacementOnItsWay() {
    Placed order = shipping.dueInCash(shopper);
    shipping.shipped(order);
    Instant saleArrived = deliveredAtOf(order, "AWB-" + order.number());

    new DeliveredOrders(
            shop.getBean(OrderBook.class),
            shop.getBean(ShipRequests.class),
            shop.getBean(ShippingApi.class),
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class))
        .markParcel(new OrderDelivered(order.id(), order.number(), shopper.id(), Instant.now(), Delivering.today()));

    assertThat(shipping.factsOf(order).parcels())
        .containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-" + order.number() + " IN_TRANSIT");
    assertThat(deliveredAtOf(order, "AWB-" + order.number())).isEqualTo(saleArrived);
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).isNull();
    assertThat(shop.getBean(StatusHistory.class).deliveredAt(order.id())).contains(saleArrived);
  }

  /**
   * R1 of docs/design/test/issue-455-day-of-delivery.md: the replacement gets the day of its delivery as the sale does.
   * The admin's answer offers the days from the one it left to today; a day before it left, or after today, is
   * refused and changes nothing. Given three days after it left, the day stands in the history, the answer and the
   * email, the replacement's parcel keeps the moment of the press, and the order, replaced, has no window of a return.
   */
  @Test
  void theReplacementIsDeliveredOnTheDayGiven() {
    Placed order = shipping.dueInCash(shopper);
    shipping.shipped(order);
    LocalDate left =
        DeliveryDays.dayOf(
            database
                .queryForObject(
                    "SELECT at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'REPLACEMENT_SHIPPED'",
                    Timestamp.class,
                    order.id().value())
                .toInstant());
    LocalDate before = Delivering.today();
    JsonNode days = shipping.adminRead(order).required("deliveryDays");
    assertThat(days.required("earliest").asString()).isEqualTo(left.toString());
    assertThat(days.required("latest").asString()).isIn(before.toString(), Delivering.today().toString());
    Facts shipped = shipping.factsOf(order);
    assertRefused(
        ShippingReplacements.deliver(
            shipping.admin, order.number(), "REPLACEMENT_SHIPPED", left.minusDays(1).toString(), key()),
        400,
        "delivered_before_shipping");
    assertRefused(
        ShippingReplacements.deliver(
            shipping.admin, order.number(), "REPLACEMENT_SHIPPED", Delivering.today().plusDays(1).toString(), key()),
        400,
        "delivered_in_the_future");
    assertThat(shipping.factsOf(order)).isEqualTo(shipped);
    LocalDate on = left.plusDays(1);

    Moved moved =
        new AdminDeliveries(
                shop.getBean(OrderBook.class),
                new OrderStates(
                    shop.getBean(StatusHistory.class), shop, Clock.offset(clock, Duration.ofDays(3)), transactions))
            .deliverReplacement(
                new UserId(shipping.admin.id()), order.number(), OrderStatus.REPLACEMENT_SHIPPED, on, UUID.randomUUID());

    assertThat(moved.deliveredOn()).isEqualTo(on);
    assertThat(
            database.queryForObject(
                "SELECT delivered_on FROM orders.order_status_history WHERE order_id = ? AND to_status = 'REPLACED'",
                LocalDate.class,
                order.id().value()))
        .isEqualTo(on);
    assertThat(shipping.replacedEmailOf(order).text())
        .contains("was delivered on " + DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH).format(on) + ".\n");
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).as("the moment of the press").isEqualTo(moved.at());
    JsonNode read = shipping.adminRead(order);
    assertThat(read.required("status").asString()).isEqualTo("REPLACED");
    assertThat(read.required("returnLastDay").isNull()).as("a replacement starts no window").isTrue();
    assertThat(read.required("deliveryDays").isNull()).isTrue();
    JsonNode history = read.required("history");
    assertThat(history.get(history.size() - 1).required("deliveredOn").asString()).isEqualTo(on.toString());
  }

  // Helpers.

  private static String key() {
    return UUID.randomUUID().toString();
  }

  /** The listeners of a shipped or delivered replacement, called here on the test's own thread. */
  private ReplacementsShipped listeners() {
    return new ReplacementsShipped(
        shop.getBean(OrderBook.class),
        shop.getBean(ReplacementShipRequests.class),
        shop.getBean(ShippingApi.class),
        shop.getBean(InvoiceApi.class),
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class));
  }

  private @Nullable Instant deliveredAtOf(Placed order, String trackingNumber) {
    Timestamp at =
        database.queryForObject(
            "SELECT delivered_at FROM shipping.shipments WHERE order_id = ? AND tracking_number = ?",
            Timestamp.class,
            order.id().value(),
            trackingNumber);
    return at == null ? null : at.toInstant();
  }
}
