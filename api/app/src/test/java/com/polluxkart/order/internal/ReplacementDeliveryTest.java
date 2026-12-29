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
import com.polluxkart.shipping.api.ShippingApi;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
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

    listeners().markParcel(new OrderReplaced(order.id(), order.number(), shopper.id(), at.plusSeconds(3600)));
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).as("a repeat changes nothing").isEqualTo(at);

    // The email says the moment of the move, not of its listener: an event of an hour long ago, told now.
    Placed other = shipping.dueAndPaid(shopper).order();
    shipping.shipped(other);
    listeners()
        .tell(new OrderReplaced(other.id(), other.number(), shopper.id(), Instant.parse("2026-12-29T10:00:00Z")));
    assertThat(shipping.replacedEmailOf(other).text())
        .contains("was delivered on 29 December 2026, 3:30 PM.");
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
        .markParcel(new OrderDelivered(order.id(), order.number(), shopper.id(), Instant.now()));

    assertThat(shipping.factsOf(order).parcels())
        .containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-" + order.number() + " IN_TRANSIT");
    assertThat(deliveredAtOf(order, "AWB-" + order.number())).isEqualTo(saleArrived);
    assertThat(deliveredAtOf(order, "AGAIN-" + order.number())).isNull();
    assertThat(shop.getBean(StatusHistory.class).deliveredAt(order.id())).contains(saleArrived);
  }

  // Helpers.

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
