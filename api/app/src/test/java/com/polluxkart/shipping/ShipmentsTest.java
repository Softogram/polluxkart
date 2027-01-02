package com.polluxkart.shipping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.TableOwner;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shipping.api.CorrectTracking;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The parcels of orders that the shipping service keeps (#149), through its interface as the order service calls it.
 * A parcel names an order of another service, which this one never reads, so each test makes up its orders' ids. The
 * ids are those of docs/design/test/issue-149-pack-and-ship.md.
 */
@IntegrationTest
class ShipmentsTest {

  private static final String COURIERS = "/api/v1/admin/shipping/couriers";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ShippingApi shipping;
  @Autowired private JdbcTemplate database;

  private Browser admin;
  private CourierId swift;

  @BeforeEach
  void anAdminAndACourier() {
    admin = people.admin(port).browser();
    swift = add("https://courier.example/track/{number}");
  }

  /** A parcel can leave with a courier that the shop offers, and a tracking number of 1 to 40 tidy signs. */
  @Test
  void aParcelIsCheckedBeforeItLeaves() {
    CourierId hidden = add(null);
    Answer hid = admin.put(COURIERS + "/" + hidden.value() + "/status", Map.of("status", "HIDDEN"));
    assertThat(hid.status()).as(hid.body()).isEqualTo(204);

    assertThat(shipping.checkParcel(swift, "  AWB   123 ")).isEqualTo(new Parcel(swift, "AWB 123"));
    assertThat(shipping.checkParcel(swift, "न".repeat(40)).trackingNumber()).hasSize(40);
    assertRefused(() -> shipping.checkParcel(new CourierId(UUID.randomUUID()), "AWB1"), "courier_not_found");
    assertRefused(() -> shipping.checkParcel(hidden, "AWB1"), "courier_hidden");
    for (String wrong : new String[] {"", "  \n\t ", "A".repeat(41)}) {
      assertRefused(() -> shipping.checkParcel(swift, wrong), "tracking_number_invalid");
    }
  }

  /** H1: the same parcel recorded twice with one key is one parcel, with the same answer. */
  @Test
  void aParcelRecordedTwiceWithOneKeyIsOneParcel() {
    var order = new OrderId(UUID.randomUUID());
    var asked = new RecordShipment(order, new Parcel(swift, "AWB 9/1"), UUID.randomUUID());

    Shipment first = shipping.record(asked);
    Shipment again = shipping.record(asked);

    assertThat(again).isEqualTo(first);
    assertThat(first.order()).isEqualTo(order);
    assertThat(first.courierId()).isEqualTo(swift);
    assertThat(first.trackingNumber()).isEqualTo("AWB 9/1");
    assertThat(first.trackingLink()).isEqualTo("https://courier.example/track/AWB%209%2F1");
    assertThat(shipping.shipmentsOf(List.of(order))).containsExactly(first);
    assertThat(rowsOf(order)).isOne();
  }

  /**
   * H2: an order has one parcel on its way. Another key for the same order, and the key of one parcel with another,
   * are mistakes of the caller, and change nothing.
   */
  @Test
  void anOrderHasOneParcelOnItsWay() {
    var order = new OrderId(UUID.randomUUID());
    UUID key = UUID.randomUUID();
    Shipment first = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), key));

    assertThatThrownBy(() -> shipping.record(new RecordShipment(order, new Parcel(swift, "AWB2"), UUID.randomUUID())))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> shipping.record(new RecordShipment(order, new Parcel(swift, "AWB2"), key)))
        .isInstanceOf(IllegalStateException.class);
    var other = new OrderId(UUID.randomUUID());
    assertThatThrownBy(() -> shipping.record(new RecordShipment(other, new Parcel(swift, "AWB1"), key)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(shipping.shipmentsOf(List.of(order, other))).containsExactly(first);
  }

  /** The parcels of many orders, the oldest first; a courier without a tracking page gives no link. */
  @Test
  void theParcelsOfManyOrdersComeTheOldestFirst() {
    CourierId town = add(null);
    var one = new OrderId(UUID.randomUUID());
    var other = new OrderId(UUID.randomUUID());
    Shipment first = shipping.record(new RecordShipment(one, new Parcel(swift, "AWB1"), UUID.randomUUID()));
    Shipment second = shipping.record(new RecordShipment(other, new Parcel(town, "TP-2"), UUID.randomUUID()));

    assertThat(shipping.shipmentsOf(List.of(other, one))).containsExactly(first, second);
    assertThat(second.trackingLink()).isNull();
    assertThat(shipping.shipmentsOf(List.of())).isEmpty();
    assertThat(shipping.shipmentsOf(List.of(new OrderId(UUID.randomUUID())))).isEmpty();
  }

  /** H3: the shop's own login may not change or delete a parcel once it left. */
  @Test
  void aParcelIsNeverChangedOrDeleted() {
    var order = new OrderId(UUID.randomUUID());
    shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), UUID.randomUUID()));

    for (String statement :
        List.of(
            "UPDATE shipping.shipments SET tracking_number = 'AWB2' WHERE order_id = ?",
            "DELETE FROM shipping.shipments WHERE order_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, order.value()))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(rowsOf(order)).isOne();
  }

  /**
   * T1 and T4 of #150: a parcel on its way is marked delivered once, at the order's moment, and a repeat changes
   * nothing. An order without a parcel is a mistake of the caller.
   */
  @Test
  void aParcelIsDeliveredOnce() {
    var order = new OrderId(UUID.randomUUID());
    UUID key = UUID.randomUUID();
    Shipment left = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), key));
    assertThat(left.deliveredAt()).as("on its way").isNull();
    Instant at = Instant.parse("2026-12-27T10:00:00.123456Z");

    Shipment delivered = shipping.markDelivered(order, key, at);
    Shipment again = shipping.markDelivered(order, key, at.plusSeconds(3600));

    assertThat(delivered.deliveredAt()).isEqualTo(at);
    assertThat(delivered).isEqualTo(new Shipment(
        left.id(), order, swift, left.courier(), "AWB1", left.trackingLink(), left.recordedAt(), at, null));
    assertThat(again).isEqualTo(delivered);
    assertThat(shipping.shipmentsOf(List.of(order))).containsExactly(delivered);
    assertThat(statusOf(order)).isEqualTo("DELIVERED");
    assertThatThrownBy(() -> shipping.markDelivered(new OrderId(UUID.randomUUID()), key, at))
        .as("the key of another order's parcel")
        .isInstanceOf(IllegalStateException.class);

    // A moment finer than the database keeps is cut to the microsecond, as every moment of the shop is. The driver
    // would round it to the nearest one instead.
    var finer = new OrderId(UUID.randomUUID());
    UUID finerKey = UUID.randomUUID();
    shipping.record(new RecordShipment(finer, new Parcel(swift, "AWB2"), finerKey));
    assertThat(shipping.markDelivered(finer, finerKey, Instant.parse("2026-12-27T10:00:00.123456789Z")).deliveredAt())
        .isEqualTo(Instant.parse("2026-12-27T10:00:00.123456Z"));
  }

  /**
   * P1 and P2 of #435: an order with two parcels, the sale's delivered and its replacement's on its way. A late repeat
   * of the sale's delivery names the sale's key and leaves the replacement's parcel on its way; the replacement's own
   * key marks only it. A key that recorded no parcel is a mistake of the caller, never another parcel.
   */
  @Test
  void eachParcelOfAnOrderIsDeliveredByItsOwnKey() {
    var order = new OrderId(UUID.randomUUID());
    UUID sale = UUID.randomUUID();
    UUID replacement = UUID.randomUUID();
    shipping.record(new RecordShipment(order, new Parcel(swift, "AWB-SALE"), sale));
    Instant saleAt = Instant.parse("2026-12-27T10:00:00Z");
    shipping.markDelivered(order, sale, saleAt);
    Shipment second = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB-AGAIN"), replacement));

    Shipment late = shipping.markDelivered(order, sale, Instant.parse("2026-12-29T10:00:00Z"));

    assertThat(late.trackingNumber()).isEqualTo("AWB-SALE");
    assertThat(late.deliveredAt()).isEqualTo(saleAt);
    assertThat(shipping.shipmentsOf(List.of(order)))
        .extracting(Shipment::trackingNumber, Shipment::deliveredAt)
        .containsExactly(tuple("AWB-SALE", saleAt), tuple("AWB-AGAIN", null));
    assertThatThrownBy(() -> shipping.markDelivered(order, UUID.randomUUID(), saleAt))
        .isInstanceOf(IllegalStateException.class);

    Instant replacedAt = Instant.parse("2026-12-30T10:00:00Z");
    Shipment delivered = shipping.markDelivered(order, replacement, replacedAt);

    assertThat(delivered.id()).isEqualTo(second.id());
    assertThat(shipping.shipmentsOf(List.of(order)))
        .extracting(Shipment::trackingNumber, Shipment::deliveredAt)
        .containsExactly(tuple("AWB-SALE", saleAt), tuple("AWB-AGAIN", replacedAt));
  }

  /** T2 of #150: delivered has its moment, and a moment means delivered; a status is one of those known. */
  @Test
  void aDeliveredParcelHasItsMoment() {
    var order = new OrderId(UUID.randomUUID());
    shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), UUID.randomUUID()));

    assertThatThrownBy(
            () -> database.update("UPDATE shipping.shipments SET status = 'DELIVERED' WHERE order_id = ?", order.value()))
        .hasMessageContaining("shipments_delivered_when");
    for (String status : List.of("'LOST'", "'DELIVERED'")) {
      assertThatThrownBy(
              () ->
                  database.update(
                      """
                      INSERT INTO shipping.shipments
                          (id, order_id, shipping_key, courier_id, tracking_number, status, recorded_at)
                      VALUES (?, ?, ?, ?, 'AWB9', %s, now())
                      """
                          .formatted(status),
                      UUID.randomUUID(),
                      UUID.randomUUID(),
                      UUID.randomUUID(),
                      swift.value()))
          .as(status)
          .hasMessageContaining(status.equals("'LOST'") ? "shipments_status_known" : "shipments_delivered_when");
    }
    assertThat(statusOf(order)).isEqualTo("IN_TRANSIT");
  }

  /**
   * T3 of #150: a parcel changes once, from on its way to delivered, and nothing else of it ever changes: not by the
   * shop's own login, and not by one with every right, which the trigger stops.
   */
  @Test
  void aParcelChangesOnlyOnceAndOnlyToDelivered() {
    var order = new OrderId(UUID.randomUUID());
    Shipment left = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), UUID.randomUUID()));
    UUID id = left.id();
    assertThatThrownBy(
            () -> database.update("UPDATE shipping.shipments SET delivered_at = now() WHERE order_id = ?", order.value()))
        .as("a moment without the status")
        .hasMessageContaining("shipments_only_move_on");
    assertThat(
            TableOwner.tries(
                "UPDATE shipping.shipments SET status = 'DELIVERED', delivered_at = now(), tracking_number = 'AWB2'"
                    + " WHERE id = '" + id + "'"))
        .as("delivered, with another number")
        .contains("shipments_only_move_on");
    assertThat(
            database.update(
                "UPDATE shipping.shipments SET status = 'DELIVERED', delivered_at = now() WHERE order_id = ?",
                order.value()))
        .isOne();

    for (String change :
        List.of(
            "delivered_at = now() + interval '1 hour'",
            "status = 'IN_TRANSIT', delivered_at = NULL",
            "status = 'DELIVERED'")) {
      assertThatThrownBy(
              () -> database.update("UPDATE shipping.shipments SET " + change + " WHERE order_id = ?", order.value()))
          .as(change)
          .hasMessageContaining("shipments_only_move_on");
    }
    for (String change :
        List.of(
            "courier_id = gen_random_uuid()",
            "tracking_number = 'AWB2'",
            "shipping_key = gen_random_uuid()",
            "order_id = gen_random_uuid()",
            "recorded_at = now()")) {
      assertThatThrownBy(
              () -> database.update("UPDATE shipping.shipments SET " + change + " WHERE order_id = ?", order.value()))
          .as(change)
          .hasMessageContaining("permission denied");
      assertThat(TableOwner.tries("UPDATE shipping.shipments SET " + change + " WHERE id = '" + id + "'"))
          .as(change)
          .contains("shipments_only_move_on");
    }
    assertThat(statusOf(order)).isEqualTo("DELIVERED");
  }

  /**
   * T5 of #152: a parcel on its way comes back once, at the moment of its order's move, and is then never delivered: a
   * repeat changes nothing, and the database refuses every other change of it.
   */
  @Test
  void aParcelComesBackOnceAndIsNeverDelivered() {
    var order = new OrderId(UUID.randomUUID());
    UUID key = UUID.randomUUID();
    Shipment left = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), key));
    Instant at = Instant.parse("2026-12-28T09:00:00.123456789Z");

    Shipment back = shipping.markSentBack(order, at);
    Shipment again = shipping.markSentBack(order, at.plusSeconds(3600));

    Instant micros = Instant.parse("2026-12-28T09:00:00.123456Z");
    assertThat(back)
        .isEqualTo(
            new Shipment(
                left.id(), order, swift, left.courier(), "AWB1", left.trackingLink(), left.recordedAt(), null, micros));
    assertThat(again).as("a repeat changes nothing").isEqualTo(back);
    assertThat(statusOf(order)).isEqualTo("SENT_BACK");
    assertThatThrownBy(() -> shipping.markDelivered(order, key, at)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> shipping.markSentBack(new OrderId(UUID.randomUUID()), at))
        .as("an order without a parcel")
        .isInstanceOf(IllegalStateException.class);
    for (String change :
        List.of(
            "status = 'DELIVERED', delivered_at = now(), sent_back_at = NULL",
            "status = 'IN_TRANSIT', sent_back_at = NULL",
            "sent_back_at = now()",
            "status = 'SENT_BACK'")) {
      assertThatThrownBy(
              () -> database.update("UPDATE shipping.shipments SET " + change + " WHERE order_id = ?", order.value()))
          .as(change)
          .hasMessageContaining("shipments_only_move_on");
    }
    assertThat(shipping.shipmentsOf(List.of(order))).containsExactly(back);
  }

  /**
   * T6 of #152: a delivered parcel never comes back, and a parcel has the moment of its coming back exactly when it
   * came back.
   */
  @Test
  void aDeliveredParcelNeverComesBack() {
    var delivered = new OrderId(UUID.randomUUID());
    UUID key = UUID.randomUUID();
    shipping.record(new RecordShipment(delivered, new Parcel(swift, "AWB1"), key));
    shipping.markDelivered(delivered, key, Instant.parse("2026-12-28T09:00:00Z"));

    assertThatThrownBy(() -> shipping.markSentBack(delivered, Instant.now())).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE shipping.shipments SET status = 'SENT_BACK', sent_back_at = now(), delivered_at = NULL"
                        + " WHERE order_id = ?",
                    delivered.value()))
        .hasMessageContaining("shipments_only_move_on");
    assertThat(statusOf(delivered)).isEqualTo("DELIVERED");

    var onItsWay = new OrderId(UUID.randomUUID());
    shipping.record(new RecordShipment(onItsWay, new Parcel(swift, "AWB2"), UUID.randomUUID()));
    assertThatThrownBy(
            () -> database.update("UPDATE shipping.shipments SET status = 'SENT_BACK' WHERE order_id = ?", onItsWay.value()))
        .as("come back without its moment")
        .hasMessageContaining("shipments_sent_back_when");
    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE shipping.shipments SET status = 'SENT_BACK', sent_back_at = now(), delivered_at = now()"
                        + " WHERE order_id = ?",
                    onItsWay.value()))
        .as("come back and delivered at once")
        .hasMessageContaining("shipments_delivered_when");
    assertThatThrownBy(
            () ->
                database.update(
                    """
                    INSERT INTO shipping.shipments
                        (id, order_id, shipping_key, courier_id, tracking_number, status, recorded_at)
                    VALUES (?, ?, ?, ?, 'AWB9', 'SENT_BACK', now())
                    """,
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    swift.value()))
        .hasMessageContaining("shipments_sent_back_when");
    assertThat(statusOf(onItsWay)).isEqualTo("IN_TRANSIT");
  }

  /**
   * K1 of #453: a correction is recorded once for its key, and the parcel is shown with its newest number everywhere,
   * while it keeps the number that it left with: a repeat of its shipping still finds the same parcel.
   */
  @Test
  void aCorrectedParcelIsShownWithItsNewestNumber() {
    var order = new OrderId(UUID.randomUUID());
    UUID shippingKey = UUID.randomUUID();
    var left = new RecordShipment(order, new Parcel(swift, "AWB 1"), shippingKey);
    shipping.record(left);
    var first = new CorrectTracking(order, shippingKey, UUID.randomUUID(), 1, "AWB 1", "AWB 2", Instant.now());

    Shipment corrected = shipping.correctTrackingNumber(first);

    assertThat(corrected.trackingNumber()).isEqualTo("AWB 2");
    assertThat(corrected.trackingLink()).isEqualTo("https://courier.example/track/AWB%202");
    assertThat(shipping.correctTrackingNumber(first)).as("a repeat").isEqualTo(corrected);
    assertThat(shipping.shipmentsOf(List.of(order))).containsExactly(corrected);
    assertThat(shipping.record(left)).as("the same parcel").isEqualTo(corrected);
    var second = new CorrectTracking(order, shippingKey, UUID.randomUUID(), 2, "AWB 2", "AWB 3", Instant.now());
    assertThat(shipping.correctTrackingNumber(second).trackingNumber()).isEqualTo("AWB 3");
    assertThat(shipping.correctTrackingNumber(first).trackingNumber()).as("a late repeat").isEqualTo("AWB 3");
    assertThat(
            database.queryForObject(
                "SELECT tracking_number FROM shipping.shipments WHERE order_id = ?", String.class, order.value()))
        .isEqualTo("AWB 1");
    assertThat(shipping.tidyTrackingNumber("  AWB   4 ")).isEqualTo("AWB 4");
    assertRefused(() -> shipping.tidyTrackingNumber(" "), "tracking_number_invalid");
  }

  /**
   * K2 of #453: a key with other details, a position that another key took, and a parcel of another order are mistakes
   * of the caller, and change nothing. A parcel delivered since still takes a correction.
   */
  @Test
  void aCorrectionThatIsNotTheSameIsRefused() {
    var order = new OrderId(UUID.randomUUID());
    UUID shippingKey = UUID.randomUUID();
    shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), shippingKey));
    UUID key = UUID.randomUUID();
    shipping.correctTrackingNumber(new CorrectTracking(order, shippingKey, key, 1, "AWB1", "AWB2", Instant.now()));

    assertThatThrownBy(
            () ->
                shipping.correctTrackingNumber(
                    new CorrectTracking(order, shippingKey, key, 1, "AWB1", "AWB9", Instant.now())))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () ->
                shipping.correctTrackingNumber(
                    new CorrectTracking(order, shippingKey, UUID.randomUUID(), 1, "AWB1", "AWB9", Instant.now())))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () ->
                shipping.correctTrackingNumber(
                    new CorrectTracking(
                        new OrderId(UUID.randomUUID()), shippingKey, UUID.randomUUID(), 2, "AWB2", "AWB9", Instant.now())))
        .isInstanceOf(IllegalStateException.class);
    assertThat(shipping.shipmentsOf(List.of(order)).getFirst().trackingNumber()).isEqualTo("AWB2");

    shipping.markDelivered(order, shippingKey, Instant.now());
    assertThat(
            shipping
                .correctTrackingNumber(
                    new CorrectTracking(order, shippingKey, UUID.randomUUID(), 2, "AWB2", "AWB3", Instant.now()))
                .trackingNumber())
        .isEqualTo("AWB3");
  }

  /**
   * T6 of #453: in the database, each correction of a parcel starts from its number now, changes it, keeps tidy
   * numbers, takes its position and its key once, and is never changed or deleted.
   */
  @Test
  void theDatabaseKeepsTheChainOfCorrections() {
    var order = new OrderId(UUID.randomUUID());
    UUID shippingKey = UUID.randomUUID();
    UUID parcel = shipping.record(new RecordShipment(order, new Parcel(swift, "AWB1"), shippingKey)).id();

    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 1, "AWB0", "AWB2"))
        .hasMessageContaining("tracking_corrections_chain");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 2, "AWB1", "AWB2"))
        .hasMessageContaining("tracking_corrections_chain");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 1, "AWB1", "AWB1"))
        .hasMessageContaining("tracking_corrections_change");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 1, "AWB1", " AWB2"))
        .hasMessageContaining("tracking_corrections_to_number_tidy");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 1, "AWB1", "A".repeat(41)))
        .hasMessageContaining("tracking_corrections_to_number_length");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 0, "AWB1", "AWB2"))
        .as("no correction before it")
        .hasMessageContaining("tracking_corrections_chain");
    UUID key = UUID.randomUUID();
    assertThat(correction(key, parcel, 1, "AWB1", "AWB2")).isOne();
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 1, "AWB1", "AWB3"))
        .hasMessageContaining("tracking_corrections_position_once");
    assertThatThrownBy(() -> correction(key, parcel, 2, "AWB2", "AWB3"))
        .hasMessageContaining("tracking_corrections_pkey");
    assertThatThrownBy(() -> correction(UUID.randomUUID(), parcel, 2, "AWB1", "AWB3"))
        .hasMessageContaining("tracking_corrections_chain");
    assertThat(correction(UUID.randomUUID(), parcel, 2, "AWB2", "AWB3")).isOne();
    for (String statement :
        List.of(
            "UPDATE shipping.tracking_corrections SET to_number = 'AWB9' WHERE shipment_id = ?",
            "DELETE FROM shipping.tracking_corrections WHERE shipment_id = ?")) {
      assertThatThrownBy(() -> database.update(statement, parcel))
          .as(statement)
          .hasMessageContaining("permission denied");
    }
    assertThat(shipping.shipmentsOf(List.of(order)).getFirst().trackingNumber()).isEqualTo("AWB3");
  }

  private int correction(UUID key, UUID parcel, int position, String from, String to) {
    return database.update(
        """
        INSERT INTO shipping.tracking_corrections
            (correction_key, shipment_id, position, from_number, to_number, corrected_at)
        VALUES (?, ?, ?, ?, ?, now())
        """,
        key,
        parcel,
        position,
        from,
        to);
  }

  private String statusOf(OrderId order) {
    return database.queryForObject(
        "SELECT status FROM shipping.shipments WHERE order_id = ?", String.class, order.value());
  }

  private CourierId add(@Nullable String page) {
    Map<String, String> form = new HashMap<>();
    form.put("name", "Parcels " + UUID.randomUUID().toString().substring(0, 8));
    if (page != null) {
      form.put("trackingPage", page);
    }
    Answer added = admin.post(COURIERS, form);
    assertThat(added.status()).as(added.body()).isEqualTo(201);
    return new CourierId(UUID.fromString(JSON.readTree(added.body()).required("id").asString()));
  }

  private int rowsOf(OrderId order) {
    return database.queryForObject(
        "SELECT count(*) FROM shipping.shipments WHERE order_id = ?", Integer.class, order.value());
  }

  private static void assertRefused(Runnable call, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ServiceException.class, refusal -> assertThat(refusal.errorCode().code()).isEqualTo(code));
  }
}
