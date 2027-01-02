package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Delivering.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.CollectedCash;
import com.polluxkart.order.internal.persistence.Consignments;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.OrdersForAdmins;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.StatusHistory;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.ShippingApi;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The day of delivery, typed by the admin (#455): an admin who marks a shipped order delivered gives the day on which
 * the courier delivered it, and the 7 days of a return count from that day, not from the press. The orders are placed
 * through the checkout, shipped with a real parcel and delivered over the admin's address. A press on a later day than
 * today is made by the shop's own action of deliveries with a clock moved forward, as a shop that runs then would make
 * it, because a delivery is never written on a day before its parcel left. The ids are those of
 * docs/design/test/issue-455-day-of-delivery.md.
 */
@IntegrationTest
class DeliveryDayTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private Clock clock;

  private Delivering delivering;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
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
   * D1: the admin marks an order delivered three days after it left, on the day after it left. The history keeps the
   * day given and the moment of the press; the last day of a return is 7 days after the day given, as the admin's page
   * and the shopper's page say; the email, the audit entry, both histories and the shopper's copy of their data name
   * the day given; the parcel keeps the moment of the press, when the shop learnt of it.
   */
  @Test
  void anAdminMarksAnOrderDeliveredOnAnEarlierDay() {
    Placed order = delivering.shippedInCash(shopper);
    LocalDate left = DeliveryDays.dayOf(delivering.enteredAtOf(order, "SHIPPED"));
    LocalDate on = left.plusDays(1);

    Moved moved =
        deliveriesAt(Clock.offset(clock, Duration.ofDays(3)))
            .deliver(who(), order.number(), OrderStatus.SHIPPED, on, UUID.randomUUID());

    assertThat(moved.deliveredOn()).isEqualTo(on);
    LocalDate pressed = DeliveryDays.dayOf(moved.at());
    assertThat(pressed).isAfterOrEqualTo(left.plusDays(3));
    Map<String, Object> row =
        database.queryForMap(
            """
            SELECT id, at, delivered_on FROM orders.order_status_history
             WHERE order_id = ? AND from_status = 'SHIPPED' AND to_status = 'DELIVERED'
            """,
            order.id().value());
    assertThat(((Timestamp) row.get("at")).toInstant()).as("the moment of the press").isEqualTo(moved.at());
    assertThat(delivering.deliveredOnOf(order)).as("the day given").isEqualTo(on);
    JsonNode read = delivering.adminRead(order);
    assertThat(read.required("returnLastDay").asString())
        .as("7 days after the day given, not after the press")
        .isEqualTo(on.plusDays(7).toString())
        .isNotEqualTo(pressed.plusDays(7).toString());
    assertThat(read.required("returnWindowOpen").asBoolean()).isTrue();
    assertThat(windowsAt(Clock.fixed(moved.at(), ZoneOffset.UTC)).stateOf(shown(order)).window().lastDay())
        .isEqualTo(on.plusDays(7));
    assertThat(Cancelling.read(shopper, order).required("returnLastDay").asString()).isEqualTo(on.plusDays(7).toString());
    JsonNode adminStep = last(read.required("history"));
    assertThat(adminStep.required("deliveredOn").asString()).isEqualTo(on.toString());
    assertThat(Instant.parse(adminStep.required("at").asString())).isEqualTo(moved.at());
    assertThat(read.required("deliveryDays").isNull()).as("delivered, so nothing more to deliver").isTrue();
    JsonNode shopperStep = last(Cancelling.read(shopper, order).required("history"));
    assertThat(shopperStep.required("deliveredOn").asString()).isEqualTo(on.toString());
    JsonNode copied =
        exportOf(shopper).required("orders").valueStream()
            .filter(each -> each.required("number").asString().equals(order.number()))
            .findFirst()
            .orElseThrow();
    assertThat(last(copied.required("history")).required("deliveredOn").asString())
        .as("the shopper's copy of their data")
        .isEqualTo(on.toString());
    assertThat(delivering.emailOf(order).text())
        .startsWith("Your order " + order.number() + " was delivered on " + DAY.format(on) + ".\n\n");
    assertThat(delivering.parcelDeliveredAtOf(order)).as("when the shop learnt of it").isEqualTo(moved.at());
    UUID move = (UUID) row.get("id");
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> database.queryForObject("SELECT count(*) = 1 FROM audit.audit_log WHERE id = ?", Boolean.class, move));
    assertThat(database.queryForObject("SELECT changes::text FROM audit.audit_log WHERE id = ?", String.class, move))
        .isEqualTo(
            "[{\"after\": \"DELIVERED\", \"field\": \"ORDER_STATUS\", \"before\": \"SHIPPED\"},"
                + " {\"after\": \""
                + on
                + "\", \"field\": \"ORDER_DELIVERED_ON\", \"before\": null}]");
    List<SavedOrder.Step> steps =
        shop.getBean(OrderDataApi.class).ordersOf(shopper.id()).stream()
            .filter(each -> each.number().equals(order.number()))
            .findFirst()
            .orElseThrow()
            .history();
    assertThat(steps.stream().map(SavedOrder.Step::status)).containsExactly("CONFIRMED", "PACKED", "SHIPPED", "DELIVERED");
    assertThat(steps.stream().map(SavedOrder.Step::deliveredOn)).containsExactly(null, null, null, on);
  }

  /**
   * D2: while the order is shipped, the admin's answer offers the days of its delivery, from the day it left to today
   * in India, and the page's first choice, today, is delivered over the admin's address. Before it left, and once it
   * was delivered, the answer offers none.
   */
  @Test
  void theAdminsAnswerOffersTheDaysOfTheDelivery() {
    Placed packed = delivering.shipping.packedInCash(shopper);
    assertThat(delivering.adminRead(packed).required("deliveryDays").isNull()).as("not shipped yet").isTrue();
    Placed order = delivering.shippedInCash(shopper);
    LocalDate before = Delivering.today();

    JsonNode days = delivering.adminRead(order).required("deliveryDays");

    LocalDate after = Delivering.today();
    assertThat(days.propertyNames()).containsExactly("earliest", "latest");
    assertThat(days.required("earliest").asString())
        .isEqualTo(DeliveryDays.dayOf(delivering.enteredAtOf(order, "SHIPPED")).toString());
    assertThat(days.required("latest").asString()).isIn(before.toString(), after.toString());
    JsonNode delivered =
        assertDelivered(
            Delivering.deliver(admin, order.number(), "SHIPPED", days.required("latest").asString(), key()), order);
    assertThat(delivered.required("deliveredOn").asString()).isEqualTo(days.required("latest").asString());
    assertThat(delivering.adminRead(order).required("deliveryDays").isNull()).isTrue();
  }

  /**
   * D3: a day before the parcel left, and a day after today in India, are refused each with its own code and the
   * sentence that says why, and change nothing. A refused press wrote nothing, so its key then delivers on a right day.
   */
  @Test
  void aDayBeforeShippingOrAfterTodayIsRefused() {
    Placed order = delivering.shippedInCash(shopper);
    Facts before = delivering.factsOf(order);
    LocalDate left = DeliveryDays.dayOf(delivering.enteredAtOf(order, "SHIPPED"));
    String key = key();

    var early = Delivering.deliver(admin, order.number(), "SHIPPED", left.minusDays(1).toString(), key);
    assertRefused(early, 400, "delivered_before_shipping");
    assertThat(early.body()).contains(OrderErrorCode.DELIVERED_BEFORE_SHIPPING.title());
    assertRefused(
        Delivering.deliver(admin, order.number(), "SHIPPED", left.minusYears(1).toString(), key),
        400,
        "delivered_before_shipping");
    var late = Delivering.deliver(admin, order.number(), "SHIPPED", Delivering.today().plusDays(1).toString(), key);
    assertRefused(late, 400, "delivered_in_the_future");
    assertThat(late.body()).contains(OrderErrorCode.DELIVERED_IN_THE_FUTURE.title());
    assertRefused(
        Delivering.deliver(admin, order.number(), "SHIPPED", "2999-12-31", key), 400, "delivered_in_the_future");
    assertThat(delivering.factsOf(order)).isEqualTo(before);

    assertDelivered(Delivering.deliver(admin, order.number(), "SHIPPED", key), order);
    assertThat(delivering.factsOf(order).status()).isEqualTo("DELIVERED");
  }

  /**
   * D4: the day of India, not of UTC. A press a minute after midnight in India is at 18:31 UTC of the day before, and
   * its today is the new day: that day is a day of delivery, and the next one is in the future.
   */
  @Test
  void aPressJustAfterMidnightInIndiaIsOnTheNewDay() {
    Placed order = delivering.shippedInCash(shopper);
    Placed other = delivering.shippedInCash(shopper);
    LocalDate day = Delivering.today().plusDays(2);
    Instant justAfterMidnight = LocalDateTime.of(day, LocalTime.of(0, 1)).atZone(ReturnWindow.INDIA).toInstant();
    assertThat(justAfterMidnight.atOffset(ZoneOffset.UTC).toLocalDate()).isEqualTo(day.minusDays(1));
    AdminDeliveries then = deliveriesAt(Clock.fixed(justAfterMidnight, ZoneOffset.UTC));

    Moved moved = then.deliver(who(), order.number(), OrderStatus.SHIPPED, day, UUID.randomUUID());

    assertThat(moved.deliveredOn()).isEqualTo(day);
    assertThat(delivering.deliveredOnOf(order)).isEqualTo(day);
    assertThat(delivering.adminRead(order).required("returnLastDay").asString()).isEqualTo(day.plusDays(7).toString());
    Facts before = delivering.factsOf(other);
    assertThat(refusal(() -> then.deliver(who(), other.number(), OrderStatus.SHIPPED, day.plusDays(1), UUID.randomUUID())))
        .isEqualTo(OrderErrorCode.DELIVERED_IN_THE_FUTURE);
    assertThat(delivering.factsOf(other)).isEqualTo(before);
  }

  /**
   * D5: the same press again, with the same day, gets the first answer, also after midnight, a day later; the same
   * key with another day is refused as the key of another move, even a day that is right.
   */
  @Test
  void theSameKeyIsTheSameDelivery() {
    Placed order = delivering.shippedInCash(shopper);
    String key = key();
    JsonNode first = assertDelivered(Delivering.deliver(admin, order.number(), "SHIPPED", key), order);
    Facts delivered = delivering.factsOf(order);
    LocalDate on = LocalDate.parse(first.required("deliveredOn").asString());

    JsonNode again = assertDelivered(Delivering.deliver(admin, order.number(), "SHIPPED", on.toString(), key), order);
    Moved nextDay =
        deliveriesAt(Clock.offset(clock, Duration.ofDays(1)))
            .deliver(who(), order.number(), OrderStatus.SHIPPED, on, UUID.fromString(key));

    assertThat(again).isEqualTo(first);
    assertThat(nextDay.at()).isEqualTo(Instant.parse(first.required("deliveredAt").asString()));
    assertThat(nextDay.deliveredOn()).isEqualTo(on);
    assertRefused(
        Delivering.deliver(admin, order.number(), "SHIPPED", on.minusDays(1).toString(), key), 400, "move_key_reused");
    assertThat(
            refusal(
                () ->
                    deliveriesAt(Clock.offset(clock, Duration.ofDays(1)))
                        .deliver(who(), order.number(), OrderStatus.SHIPPED, on.plusDays(1), UUID.fromString(key))))
        .as("another day, a right one then")
        .isEqualTo(OrderErrorCode.MOVE_KEY_REUSED);
    assertThat(delivering.factsOf(order)).isEqualTo(delivered);
    assertThat(delivered.emails()).isOne();
  }

  /**
   * D6: the days start from the day on which the parcel left, not from an earlier step. An order placed today and
   * shipped two days later, by the shop's action of shipping with its clock moved forward, is delivered a day after
   * that. The admin's page then offers the days from the day it left to that day; the day after it was placed is
   * before it left and is refused, and the day it left is taken.
   */
  @Test
  void theDaysStartFromTheDayItLeftNotFromThePlacing() {
    Placed order = delivering.shipping.packedInCash(shopper);
    shippingAt(Clock.offset(clock, Duration.ofDays(2)))
        .ship(
            who(),
            order.number(),
            OrderStatus.PACKED,
            new CourierId(UUID.fromString(delivering.courier)),
            "AWB-" + order.number(),
            null,
            UUID.randomUUID());
    LocalDate placed = DeliveryDays.dayOf(delivering.enteredAtOf(order, "CONFIRMED"));
    LocalDate left = DeliveryDays.dayOf(delivering.enteredAtOf(order, "SHIPPED"));
    assertThat(left).isEqualTo(placed.plusDays(2));
    Clock later = Clock.offset(clock, Duration.ofDays(3));
    LocalDate first = DeliveryDays.dayOf(later.instant());
    DeliveryDays offered = Objects.requireNonNull(adminOrdersAt(later).one(order.number()).deliveryDays());
    LocalDate second = DeliveryDays.dayOf(later.instant());
    assertThat(offered.earliest()).as("the day it left, not the day it was placed").isEqualTo(left);
    assertThat(offered.latest()).as("today, a day after it left").isIn(first, second).isAfter(left);
    AdminDeliveries then = deliveriesAt(later);
    Facts before = delivering.factsOf(order);

    assertThat(
            refusal(
                () -> then.deliver(who(), order.number(), OrderStatus.SHIPPED, placed.plusDays(1), UUID.randomUUID())))
        .isEqualTo(OrderErrorCode.DELIVERED_BEFORE_SHIPPING);
    assertThat(delivering.factsOf(order)).isEqualTo(before);
    assertThat(then.deliver(who(), order.number(), OrderStatus.SHIPPED, left, UUID.randomUUID()).deliveredOn())
        .isEqualTo(left);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The admin's reads of orders as they are at the moment of this clock, with the shop's return windows then. */
  private AdminOrders adminOrdersAt(Clock at) {
    return new AdminOrders(
        shop.getBean(OrdersForAdmins.class),
        shop.getBean(PaymentDataApi.class),
        shop.getBean(PaymentApi.class),
        shop.getBean(LatePaymentBook.class),
        shop.getBean(OrderInvoices.class),
        shop.getBean(ShipRequests.class),
        shop.getBean(ReplacementShipRequests.class),
        shop.getBean(ShippingApi.class),
        shop.getBean(CollectedCash.class),
        shop.getBean(CashPaybackBook.class),
        shop.getBean(SentBackLines.class),
        shop.getBean(ReturnedLines.class),
        windowsAt(at),
        shop.getBean(Consignments.class),
        shop.getBean(TrackingCorrections.class),
        at);
  }

  /** The shopper's copy of their data (#167), as the shop gives it to them. */
  private static JsonNode exportOf(Shopper shopper) {
    var answer = shopper.person().browser().post("/api/v1/me/data-export", Map.of());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The shop's action of shipping as it is at the moment of this clock, whose moves and requests are written then. */
  private AdminShipping shippingAt(Clock at) {
    return new AdminShipping(
        shop.getBean(OrderBook.class),
        shop.getBean(ShipRequests.class),
        shop.getBean(Consignments.class),
        shop.getBean(StatusHistory.class),
        new OrderStates(shop.getBean(StatusHistory.class), shop, at, transactions),
        shop.getBean(InvoiceApi.class),
        shop.getBean(ShippingApi.class),
        shop.getBean(InventoryApi.class),
        at,
        transactions);
  }

  /** The shop's action of deliveries as it is at the moment of this clock, whose moves are written then. */
  private AdminDeliveries deliveriesAt(Clock at) {
    return new AdminDeliveries(
        shop.getBean(OrderBook.class), new OrderStates(shop.getBean(StatusHistory.class), shop, at, transactions));
  }

  /** The return windows as the shop reads them at this moment, with its setting of seven days. */
  private ReturnWindows windowsAt(Clock at) {
    return new ReturnWindows(shop.getBean(ReturnRequests.class), new ReturnSettings(7), at);
  }

  private ShownOrder shown(Placed order) {
    return shop.getBean(OrderBook.class).shown(order.id()).orElseThrow();
  }

  private UserId who() {
    return new UserId(admin.id());
  }

  /** The code of the refusal, or null when it succeeded. */
  private static OrderErrorCode refusal(Runnable call) {
    try {
      call.run();
      return null;
    } catch (ServiceException refused) {
      return (OrderErrorCode) refused.errorCode();
    }
  }

  private static JsonNode last(JsonNode history) {
    return history.get(history.size() - 1);
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }
}
