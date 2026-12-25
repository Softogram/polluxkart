package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.append;
import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Shipping.Facts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * A shipping (#149) that fails after one of its steps, and is tried again: one invoice number, one parcel and one sale
 * of the units, whatever failed. A step whose answer is lost was done, and its service answered as if the database
 * went away: the stand-ins of {@link Doubles} do that once for each count that a test sets. A shipping that stopped
 * between two steps, as when the server stops, is made by doing the steps before it here. The ids are those of
 * docs/design/test/issue-149-pack-and-ship.md.
 */
@IntegrationTest
@Import(ShipFailuresTest.Doubles.class)
class ShipFailuresTest {

  /** How many answers of {@code InvoiceApi.issue} are lost next, after the invoice was issued. */
  static final AtomicInteger INVOICES_LOST = new AtomicInteger();

  /** The same for {@code ShippingApi.record}, after the parcel was recorded. */
  static final AtomicInteger SHIPMENTS_LOST = new AtomicInteger();

  /** The same for {@code InventoryApi.consume}, after the units were sold. */
  static final AtomicInteger SALES_LOST = new AtomicInteger();

  private static final List<String> PACKED = List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Shipping shipping;
  private String courier;

  @BeforeEach
  void anAdminACourierAndCompleteTaxSettings() {
    shipping = new Shipping(shop, people, port);
    courier = shipping.courier();
  }

  @AfterEach
  void mended() {
    INVOICES_LOST.set(0);
    SHIPMENTS_LOST.set(0);
    SALES_LOST.set(0);
    shipping.tidyUp();
  }

  /** F1: the answer of the invoice is lost; the admin presses again with the same key. */
  @Test
  void anInvoiceWhoseAnswerWasLostIsIssuedOnce() {
    assertOneOfEachAfterALostAnswer(INVOICES_LOST, 1, 0, "COMMITTED");
  }

  /** F2: the answer of the parcel is lost; again with the same key. */
  @Test
  void aParcelWhoseAnswerWasLostIsRecordedOnce() {
    assertOneOfEachAfterALostAnswer(SHIPMENTS_LOST, 1, 1, "COMMITTED");
  }

  /** F3: the answer of the sale is lost; again with the same key. */
  @Test
  void aSaleWhoseAnswerWasLostSellsTheUnitsOnce() {
    assertOneOfEachAfterALostAnswer(SALES_LOST, 1, 1, "CONSUMED");
  }

  /**
   * F4 and F6: the server stopped after the sale, before the move. Until it is finished the order stays packed with
   * its request, and an admin cannot cancel it; "Finish shipping" with a new key moves it, as the admin who began.
   */
  @Test
  void aShippingThatStoppedBeforeTheMoveIsFinishedByTheSameParcel() {
    Placed order = shipping.packedInCash();
    int onHand = shipping.onHand();
    UserId began = new UserId(UUID.randomUUID());
    UUID key = ShipRequestRows.write(database, order.id(), began, UUID.fromString(courier), "AWB4040");
    shop.getBean(InvoiceApi.class)
        .issue(ShippingInvoice.of(order.id(), shop.getBean(ShipRequests.class).forInvoice(order.id()).orElseThrow()));
    shop.getBean(ShippingApi.class)
        .record(new RecordShipment(order.id(), new Parcel(new CourierId(UUID.fromString(courier)), "AWB4040"), key));
    shop.getBean(InventoryApi.class)
        .consume(shop.getBean(OrderBook.class).payable(order.id()).orElseThrow().reservation());
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.status()).isEqualTo("PACKED");
    assertThat(stopped.stock()).isEqualTo("CONSUMED");
    assertRefused(
        Cancelling.cancelAsAdmin(
            shipping.admin, order.number(), "PACKED", "OTHER", "Too late.", UUID.randomUUID().toString()),
        409,
        "order_being_shipped");
    assertThat(shipping.adminRead(order).required("allowedMoves").valueStream().map(JsonNode::asString))
        .containsExactly("SHIPPED");

    assertShipped(shipping.ship(order, courier, "AWB4040", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.moves()).isEqualTo(append(PACKED, "PACKED SHIPPED ADMIN"));
    assertThat(facts.invoices()).isEqualTo(stopped.invoices()).hasSize(1);
    assertThat(facts.shipments()).isEqualTo(stopped.shipments()).hasSize(1);
    assertThat(facts.emails()).isOne();
    assertThat(shipping.onHand()).as("the units left once").isEqualTo(onHand - 1);
    assertThat(
            database.queryForObject(
                "SELECT actor_id FROM orders.order_status_history WHERE order_id = ? AND move_key = ?",
                UUID.class,
                order.id().value(),
                key))
        .isEqualTo(began.value());
  }

  /** F5: the server stopped after the request, before the invoice: "Finish shipping" does all four steps. */
  @Test
  void aShippingThatStoppedAfterItsRequestIsFinishedByTheSameParcel() {
    Placed order = shipping.packedInCash();
    int onHand = shipping.onHand();
    ShipRequestRows.write(
        database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(courier), "AWB5050");
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.invoices()).isEmpty();
    assertThat(stopped.requests()).containsExactly(courier + " AWB5050");

    assertShipped(shipping.ship(order, courier, "AWB5050", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.stock()).isEqualTo("CONSUMED");
    assertThat(facts.invoices()).hasSize(1);
    assertThat(facts.shipments()).containsExactly(courier + " AWB5050");
    assertThat(facts.emails()).isOne();
    assertThat(shipping.onHand()).isEqualTo(onHand - 1);
  }

  /**
   * F7: the tax settings lose their details after the request and before the invoice. The shipping is refused, its
   * request stays, and once the settings are complete again the same parcel ships it.
   */
  @Test
  void settingsThatChangedAfterTheRequestStopTheShippingUntilTheyAreMended() {
    Placed order = shipping.packedInCash();
    ShipRequestRows.write(
        database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(courier), "AWB7070");
    TaxSettingsPage.asANewShopHasThem(database);

    assertRefused(shipping.ship(order, courier, "AWB7070", UUID.randomUUID()), 409, "invoice_settings_incomplete");

    Facts waiting = shipping.factsOf(order);
    assertThat(waiting.status()).isEqualTo("PACKED");
    assertThat(waiting.invoices()).isEmpty();
    assertThat(waiting.requests()).containsExactly(courier + " AWB7070");
    TaxSettingsPage.complete(shipping.admin.browser());
    assertShipped(shipping.ship(order, courier, "AWB7070", UUID.randomUUID()), order);
    assertThat(shipping.factsOf(order).invoices()).hasSize(1);
  }

  /**
   * F8: the units of the order are not held any more when it is shipped, as when somebody gave them back by mistake.
   * The shipping stops before the move: the order stays packed with its request, nothing leaves the shelf, and the
   * shopper is not told that it is on its way. Its invoice stays, for the daily check and the runbook.
   */
  @Test
  void unitsThatAreNotHeldAnyMoreStopTheShippingBeforeTheMove() {
    Placed order = shipping.packedInCash();
    int onHand = shipping.onHand();
    shop.getBean(InventoryApi.class)
        .release(shop.getBean(OrderBook.class).payable(order.id()).orElseThrow().reservation());

    Answer failed = shipping.ship(order, courier, "AWB8080", UUID.randomUUID());

    assertThat(failed.status()).as(failed.body()).isEqualTo(500);
    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("PACKED");
    assertThat(facts.stock()).isEqualTo("RELEASED");
    assertThat(facts.moves()).isEqualTo(PACKED);
    assertThat(facts.requests()).containsExactly(courier + " AWB8080");
    assertThat(facts.invoices()).hasSize(1);
    assertThat(facts.emails()).isZero();
    assertThat(shipping.onHand()).as("nothing left the shelf").isEqualTo(onHand);
  }

  /**
   * The step whose answer this count loses is done, and the shipping answers that the shop is away; the order stays
   * packed with its request and cannot be cancelled. The same press again ships it with one of everything.
   */
  private void assertOneOfEachAfterALostAnswer(AtomicInteger lost, int invoices, int shipments, String stock) {
    Placed order = shipping.packedInCash();
    int onHand = shipping.onHand();
    UUID key = UUID.randomUUID();
    lost.set(1);

    Answer failed = shipping.ship(order, courier, "AWB-F", key);

    assertThat(failed.status()).as(failed.body()).isEqualTo(503);
    assertThat(lost.get()).as("the step was reached").isZero();
    Facts stopped = shipping.factsOf(order);
    assertThat(stopped.status()).isEqualTo("PACKED");
    assertThat(stopped.invoices()).hasSize(invoices);
    assertThat(stopped.shipments()).hasSize(shipments);
    assertThat(stopped.stock()).isEqualTo(stock);
    assertThat(stopped.requests()).containsExactly(courier + " AWB-F");
    assertRefused(
        Cancelling.cancelAsAdmin(
            shipping.admin, order.number(), "PACKED", "OTHER", "Too late.", UUID.randomUUID().toString()),
        409,
        "order_being_shipped");

    assertShipped(shipping.ship(order, courier, "AWB-F", key), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.stock()).isEqualTo("CONSUMED");
    assertThat(facts.moves()).isEqualTo(append(PACKED, "PACKED SHIPPED ADMIN"));
    assertThat(facts.invoices()).as("the same number").hasSize(1).containsAll(stopped.invoices());
    assertThat(facts.shipments()).containsExactly(courier + " AWB-F");
    assertThat(facts.emails()).isOne();
    assertThat(shipping.onHand()).as("the units left once").isEqualTo(onHand - 1);
  }

  /** Invoice, shipping and inventory as they are, except that each loses the next answers that its count says. */
  static class Doubles {

    @Bean
    @Primary
    InvoiceApi losingInvoices(@Qualifier("invoices") InvoiceApi real) {
      return losing(InvoiceApi.class, real, "issue", INVOICES_LOST);
    }

    @Bean
    @Primary
    ShippingApi losingShipments(@Qualifier("shipments") ShippingApi real) {
      return losing(ShippingApi.class, real, "record", SHIPMENTS_LOST);
    }

    @Bean
    @Primary
    InventoryApi losingSales(@Qualifier("inventory") InventoryApi real) {
      return losing(InventoryApi.class, real, "consume", SALES_LOST);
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
