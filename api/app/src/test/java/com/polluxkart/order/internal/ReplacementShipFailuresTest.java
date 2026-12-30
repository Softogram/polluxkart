package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.ShippingReplacements.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.ShippingReplacements.Facts;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * A shipping of a replacement (#435) that fails after one of its steps, and is tried again: one challan, one parcel of
 * the replacement and one sale of its units, whatever failed. A step whose answer is lost was done, and its service
 * answered as if the database went away: the stand-ins of {@link Doubles} do that once for each count that a test
 * sets. A shipping that stopped between two steps, as when the server stops, is made by doing the steps before it
 * here. The ids are those of docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
@Import(ReplacementShipFailuresTest.Doubles.class)
class ReplacementShipFailuresTest {

  /** How many answers of {@code InvoiceApi.issueChallan} are lost next, after the challan was issued. */
  static final AtomicInteger CHALLANS_LOST = new AtomicInteger();

  /** The same for {@code ShippingApi.record}, after the parcel was recorded. */
  static final AtomicInteger SHIPMENTS_LOST = new AtomicInteger();

  /** The same for {@code InventoryApi.consume}, after the units were sold. */
  static final AtomicInteger SALES_LOST = new AtomicInteger();

  /**
   * How many calls of {@code ShippingApi.markDelivered} do nothing next, as the listener of a delivery (#150) that has
   * not run yet.
   */
  static final AtomicInteger PARCELS_LATE = new AtomicInteger();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InventoryApi inventory;

  private ShippingReplacements shipping;

  @BeforeEach
  void anAdminACourierAndCompleteTaxSettings() {
    shipping = new ShippingReplacements(shop, people, port);
  }

  @AfterEach
  void mended() {
    CHALLANS_LOST.set(0);
    SHIPMENTS_LOST.set(0);
    SALES_LOST.set(0);
    PARCELS_LATE.set(0);
    TaxSettingsPage.complete(shipping.admin.browser());
    shipping.tidyUp();
  }

  /** F1: the answer of the challan is lost; the admin presses "Finish shipping", with another key. */
  @Test
  void aChallanWhoseAnswerWasLostIsIssuedOnce() {
    assertOneOfEachAfterALostAnswer(CHALLANS_LOST, 1, "RETURNED", "COMMITTED");
  }

  /** F2: the answer of the parcel is lost; again. */
  @Test
  void aParcelWhoseAnswerWasLostIsRecordedOnce() {
    assertOneOfEachAfterALostAnswer(SHIPMENTS_LOST, 2, "RETURNED", "COMMITTED");
  }

  /** F3: the answer of the sale is lost; again. */
  @Test
  void aSaleWhoseAnswerWasLostSellsTheUnitsOnce() {
    assertOneOfEachAfterALostAnswer(SALES_LOST, 2, "RETURNED", "CONSUMED");
  }

  /**
   * F4: the server stopped after the sale, before the move. Until it is finished the order stays at REPLACEMENT_DUE
   * with its request; "Finish shipping" with a new key moves it, as the admin who began.
   */
  @Test
  void aShippingThatStoppedBeforeTheMoveIsFinishedByTheSameParcel() {
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    int onHand = shipping.accepting.onHand(shipping.cancelling.sku());
    UserId began = new UserId(UUID.randomUUID());
    UUID key =
        ReplacementShipRequestRows.write(database, order.id(), began, UUID.fromString(shipping.courier), "AGAIN-F4");
    shop.getBean(InvoiceApi.class).issueChallan(order.id());
    shop.getBean(ShippingApi.class)
        .record(
            new RecordShipment(
                order.id(), new Parcel(new CourierId(UUID.fromString(shipping.courier)), "AGAIN-F4"), key));
    shop.getBean(InventoryApi.class).consume(new ReservationId(shipping.replacementStockOf(order)));
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(stopped.reservations()).containsExactly("RETURNED", "CONSUMED");
    assertThat(shipping.adminRead(order).required("allowedMoves").valueStream().map(JsonNode::asString))
        .containsExactly("REPLACEMENT_SHIPPED");

    assertShipped(shipping.ship(order, "AGAIN-F4", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.challans()).isEqualTo(stopped.challans()).hasSize(1);
    assertThat(facts.parcels()).hasSize(2).last().isEqualTo("AGAIN-F4 IN_TRANSIT");
    assertThat(facts.shippedEmails()).isOne();
    assertThat(shipping.accepting.onHand(shipping.cancelling.sku())).as("the units left once").isEqualTo(onHand - 1);
    assertThat(
            database.queryForObject(
                "SELECT actor_id FROM orders.order_status_history WHERE order_id = ? AND move_key = ?",
                UUID.class,
                order.id().value(),
                key))
        .isEqualTo(began.value());
  }

  /**
   * F5: the server stopped after the request, before the challan: "Finish shipping" does every step. Before that, the
   * admin's answer shows the request, and another parcel is told that shipping began.
   */
  @Test
  void aShippingThatStoppedAfterItsRequestIsFinishedByTheSameParcel() {
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    UserId began = new UserId(shipping.admin.id());
    ReplacementShipRequestRows.write(database, order.id(), began, UUID.fromString(shipping.courier), "AGAIN-F5");
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.challans()).isEmpty();
    assertThat(stopped.requests()).containsExactly("AGAIN-F5");
    JsonNode read = shipping.adminRead(order);
    assertThat(read.required("replacementShipRequest").required("trackingNumber").asString()).isEqualTo("AGAIN-F5");
    assertThat(read.required("replacementShipment").isNull()).isTrue();
    assertThat(read.required("challanNumber").isNull()).isTrue();
    assertRefused(shipping.ship(order, "AGAIN-OTHER", UUID.randomUUID()), 409, "order_being_shipped");

    assertShipped(shipping.ship(order, "AGAIN-F5", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.reservations()).containsExactly("RETURNED", "CONSUMED");
    assertThat(facts.challans()).hasSize(1);
    assertThat(facts.parcels()).hasSize(2);
    assertThat(facts.shippedEmails()).isOne();
  }

  /**
   * F6: the tax settings lose their details after the request and before the challan. The shipping is refused, its
   * request stays, and once the settings are complete again the same parcel ships it.
   */
  @Test
  void settingsThatChangedAfterTheRequestStopTheShippingUntilTheyAreMended() {
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    ReplacementShipRequestRows.write(
        database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(shipping.courier), "AGAIN-F6");
    TaxSettingsPage.asANewShopHasThem(database);

    assertRefused(shipping.ship(order, "AGAIN-F6", UUID.randomUUID()), 409, "invoice_settings_incomplete");

    Facts waiting = shipping.factsOf(order);
    assertThat(waiting.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(waiting.challans()).isEmpty();
    assertThat(waiting.requests()).containsExactly("AGAIN-F6");
    TaxSettingsPage.complete(shipping.admin.browser());
    assertShipped(shipping.ship(order, "AGAIN-F6", UUID.randomUUID()), order);
    assertThat(shipping.factsOf(order).challans()).hasSize(1);
  }

  /**
   * F7: the listener that marks the sale's parcel delivered (#150) has not run yet when the replacement ships. One
   * order has one parcel on its way at a time, so the ship step marks the sale's first, at the moment of the order's
   * move to DELIVERED, as the listener would.
   */
  @Test
  void aSaleParcelStillOnItsWayIsMarkedDeliveredFirst() {
    PARCELS_LATE.set(1);
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    assertThat(PARCELS_LATE.get()).as("the sale's listener came").isZero();
    assertThat(shipping.factsOf(order).parcels()).containsExactly("AWB-" + order.number() + " IN_TRANSIT");

    assertShipped(shipping.ship(order, "AGAIN-F7", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.parcels()).containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-F7 IN_TRANSIT");
    Timestamp delivered =
        database.queryForObject(
            "SELECT at FROM orders.order_status_history"
                + " WHERE order_id = ? AND from_status = 'SHIPPED' AND to_status = 'DELIVERED'",
            Timestamp.class,
            order.id().value());
    Timestamp marked =
        database.queryForObject(
            "SELECT delivered_at FROM shipping.shipments WHERE order_id = ? AND tracking_number = ?",
            Timestamp.class,
            order.id().value(),
            "AWB-" + order.number());
    assertThat(marked).as("the moment of the delivery").isEqualTo(delivered);
  }

  /**
   * F8: the units that the request names were let go after it was written, which nothing in the shop does to a
   * committed reservation. "Finish shipping" does not move the order without selling them: it fails, the log says
   * replacement_stock_not_consumed, and the order waits at REPLACEMENT_DUE with its request.
   */
  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void unitsLetGoAfterTheRequestStopTheShipping(CapturedOutput output) {
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    ReplacementShipRequestRows.write(
        database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(shipping.courier), "AGAIN-F8");
    var units =
        new ReservationId(
            database.queryForObject(
                "SELECT reservation_id FROM orders.replacement_ship_requests WHERE order_id = ?",
                UUID.class,
                order.id().value()));
    assertThat(inventory.release(units).outcome()).isEqualTo(MoveOutcome.DONE);

    Answer failed = shipping.ship(order, "AGAIN-F8", UUID.randomUUID());

    assertThat(failed.status()).as(failed.body()).isEqualTo(500);
    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(facts.moves()).noneMatch(move -> move.endsWith(" REPLACEMENT_SHIPPED ADMIN"));
    assertThat(facts.requests()).containsExactly("AGAIN-F8");
    assertThat(facts.shippedEmails()).isZero();
    assertThat(Logs.withEvent(output, "replacement_stock_not_consumed"))
        .anySatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString()));
  }

  private void assertOneOfEachAfterALostAnswer(AtomicInteger lost, int parcels, String... reservations) {
    Placed order = shipping.dueInCash(shipping.cancelling.shopper());
    int onHand = shipping.accepting.onHand(shipping.cancelling.sku());
    lost.set(1);

    Answer failed = shipping.ship(order, "AGAIN-F", UUID.randomUUID());

    assertThat(failed.status()).as(failed.body()).isEqualTo(503);
    assertThat(lost.get()).as("the step was reached").isZero();
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(stopped.challans()).hasSize(1);
    assertThat(stopped.parcels()).hasSize(parcels);
    assertThat(stopped.reservations()).containsExactly(reservations);
    assertThat(stopped.requests()).containsExactly("AGAIN-F");
    assertThat(stopped.shippedEmails()).isZero();
    assertThat(shipping.adminRead(order).required("replacementShipRequest").required("trackingNumber").asString())
        .isEqualTo("AGAIN-F");

    assertShipped(shipping.ship(order, "AGAIN-F", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.reservations()).containsExactly("RETURNED", "CONSUMED");
    assertThat(facts.challans()).as("the same number").isEqualTo(stopped.challans());
    assertThat(facts.parcels()).containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-F IN_TRANSIT");
    assertThat(facts.moves()).filteredOn(move -> move.endsWith(" REPLACEMENT_SHIPPED ADMIN")).hasSize(1);
    assertThat(facts.shippedEmails()).isOne();
    assertThat(shipping.accepting.onHand(shipping.cancelling.sku())).as("the units left once").isEqualTo(onHand - 1);
  }

  /** Invoice, shipping and inventory as they are, except that each loses the next answers that its count says. */
  static class Doubles {

    @Bean
    @Primary
    InvoiceApi losingChallans(@Qualifier("invoices") InvoiceApi real) {
      return losing(InvoiceApi.class, real, "issueChallan", CHALLANS_LOST);
    }

    @Bean
    @Primary
    ShippingApi losingShipments(@Qualifier("shipments") ShippingApi real) {
      ShippingApi late = late(ShippingApi.class, real, "markDelivered", PARCELS_LATE);
      return losing(ShippingApi.class, late, "record", SHIPMENTS_LOST);
    }

    @Bean
    @Primary
    InventoryApi losingSales(@Qualifier("inventory") InventoryApi real) {
      return losing(InventoryApi.class, real, "consume", SALES_LOST);
    }

    /** Does what the real one does, but for this method nothing while the count is above 0. */
    private static <T> T late(Class<T> api, T real, String method, AtomicInteger late) {
      Object stand =
          Proxy.newProxyInstance(
              api.getClassLoader(),
              new Class<?>[] {api},
              (proxy, called, arguments) -> {
                if (called.getName().equals(method) && late.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
                  return null;
                }
                try {
                  return called.invoke(real, arguments);
                } catch (InvocationTargetException e) {
                  throw e.getCause();
                }
              });
      return api.cast(stand);
    }

    /** Does what the real one does, and then, for this method, loses its answer while the count is above 0. */
    private static <T> T losing(Class<T> api, T real, String method, AtomicInteger lost) {
      Object stand =
          Proxy.newProxyInstance(
              api.getClassLoader(),
              new Class<?>[] {api},
              (proxy, called, arguments) -> {
                Object answer;
                try {
                  answer = called.invoke(real, arguments);
                } catch (InvocationTargetException e) {
                  throw e.getCause();
                }
                if (called.getName().equals(method) && lost.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
                  throw new DataAccessResourceFailureException("the answer of " + method + " was lost");
                }
                return answer;
              });
      return api.cast(stand);
    }
  }
}
