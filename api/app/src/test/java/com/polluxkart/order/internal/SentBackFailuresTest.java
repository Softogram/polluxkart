package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.SendingBack.assertSentBack;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.SendingBack.Facts;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.shipping.api.ShippingApi;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.time.Instant;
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

/**
 * What follows an order's coming back (#152) when a service that a listener calls fails after the move is saved, or
 * when an event comes twice. The move stands, and the next try does what is left once: one parcel mark, one credit
 * note, one return of the units, one refund and one email. Except in F5, the move is written as its rows alone, so
 * that only the listeners of this test get its event, on the test's own thread. The ids are those of
 * docs/design/test/issue-152-returned-to-origin.md.
 */
@IntegrationTest
class SentBackFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private SendingBack sendingBack;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    sendingBack = new SendingBack(shop, people, port);
    cancelling = sendingBack.cancelling;
    shopper = cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    sendingBack.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** F1: the parcel's listener meets a shipping service that fails: the parcel is marked when it is tried again. */
  @Test
  void aParcelWhoseMarkFailedIsMarkedWhenItIsTriedAgain() {
    Placed order = sendingBack.shippedInCash(shopper);
    OrderSentBack event = sentBackQuietly(order);
    SentBackOrders failing = listeners(ShippingApi.class, "markSentBack");

    assertThatThrownBy(() -> failing.markParcel(event)).isInstanceOf(DataAccessResourceFailureException.class);
    Facts waiting = sendingBack.factsOf(order);
    assertThat(waiting.status()).isEqualTo("RTO");
    assertThat(waiting.parcels()).as("on its way until it is tried again").containsExactly("IN_TRANSIT false false");

    listeners().markParcel(event);

    assertThat(sendingBack.factsOf(order).parcels()).containsExactly("SENT_BACK false true");
    assertThat(parcelSentBackAt(order)).isEqualTo(event.at());
  }

  /** F2: the credit note's listener meets an invoice service that fails: the credit note comes when it is tried again. */
  @Test
  void aCreditNoteThatFailedIsIssuedWhenItIsTriedAgain() {
    Placed order = sendingBack.shippedInCash(shopper);
    OrderSentBack event = sentBackQuietly(order);
    SentBackOrders failing = listeners(InvoiceApi.class, "issueCreditNote");

    assertThatThrownBy(() -> failing.credit(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(sendingBack.factsOf(order).creditNotes()).isEmpty();

    listeners().credit(event);

    assertThat(sendingBack.factsOf(order).creditNotes()).containsExactly("SENT_BACK");
  }

  /** F3: the listener of the units meets an inventory that fails: they go back on sale once, when it is tried again. */
  @Test
  void unitsThatFailedToGoBackGoBackOnceWhenTriedAgain() {
    Placed order = sendingBack.shippedInCash(shopper);
    OrderSentBack event = sentBackQuietly(order);
    int onHand = sendingBack.onHand(cancelling.sku());
    SentBackOrders failing = listeners(InventoryApi.class, "sendBack");

    assertThatThrownBy(() -> failing.restock(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(sendingBack.factsOf(order).stock()).isEqualTo("CONSUMED");
    assertThat(sendingBack.onHand(cancelling.sku())).isEqualTo(onHand);

    listeners().restock(event);
    listeners().restock(event);

    Facts facts = sendingBack.factsOf(order);
    assertThat(facts.stock()).isEqualTo("SENT_BACK");
    assertThat(facts.unitsBack()).containsExactly(cancelling.sku() + " 1");
    assertThat(sendingBack.onHand(cancelling.sku())).isEqualTo(onHand + 1);
  }

  /**
   * F4: the refund's listener meets a payment service that fails after it asked for the refund: the next try asks
   * with the same key, and makes no second refund.
   */
  @Test
  void aRefundThatFailedAfterItWasAskedIsNotMadeTwice() {
    Paid paid = sendingBack.shippedAndPaid(shopper);
    Placed order = paid.order();
    OrderSentBack event = sentBackQuietly(order);
    PaymentApi real = shop.getBean(PaymentApi.class);
    PaymentApi lost =
        (PaymentApi)
            Proxy.newProxyInstance(
                PaymentApi.class.getClassLoader(),
                new Class<?>[] {PaymentApi.class},
                (self, method, arguments) -> {
                  Object answer;
                  try {
                    answer = method.invoke(real, arguments);
                  } catch (InvocationTargetException failed) {
                    throw failed.getCause();
                  }
                  if (method.getName().equals("refund")) {
                    throw new DataAccessResourceFailureException("the answer was lost");
                  }
                  return answer;
                });

    assertThatThrownBy(() -> listeners(PaymentApi.class, lost).refund(event))
        .isInstanceOf(DataAccessResourceFailureException.class);
    listeners().refund(event);

    long total = totalOf(order);
    assertThat(sendingBack.factsOf(order).refunds()).containsExactly(total + " PROCESSED SENT_BACK");
    assertThat(sendingBack.factsOf(order).payment()).isEqualTo("REFUNDED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order)).containsExactly(SentBackOrders.keyOf(order.id(), paid.attempt()));
  }

  /**
   * F5: every listener gets the event of a real move twice, the second time an hour later: one parcel mark with the
   * first moment, one credit note, one movement, one refund and one email.
   */
  @Test
  void everyListenerThatGetsTheEventTwiceActsOnce() {
    Paid paid = sendingBack.shippedAndPaid(shopper);
    Placed order = paid.order();
    Instant at =
        Instant.parse(
            assertSentBack(sendingBack.allBack(order, UUID.randomUUID()), order).required("sentBackAt").asString());
    Facts once = sendingBack.factsOf(order);
    var later = new OrderSentBack(order.id(), order.number(), shopper.id(), at.plusSeconds(3600));
    SentBackOrders listeners = listeners();

    listeners.markParcel(later);
    listeners.credit(later);
    listeners.restock(later);
    listeners.refund(later);
    listeners.tell(later);

    assertThat(sendingBack.factsOf(order)).isEqualTo(once);
    assertThat(parcelSentBackAt(order)).isEqualTo(at);
    assertThat(once.creditNotes()).hasSize(1);
    assertThat(once.unitsBack()).hasSize(1);
    assertThat(once.refunds()).hasSize(1);
    assertThat(once.emails()).isOne();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /**
   * F6: the parcel's listener gets an order whose parcel was delivered, or that has none, which only a mistake of the
   * code sends: it fails, and writes nothing.
   */
  @Test
  void aParcelThatWasDeliveredOrThatIsNotThereIsAMistake() {
    Placed delivered = sendingBack.shippedInCash(shopper);
    assertDelivered(sendingBack.delivering.deliver(delivered, UUID.randomUUID()), delivered);
    sendingBack.factsOf(delivered);
    var event = new OrderSentBack(delivered.id(), delivered.number(), shopper.id(), Instant.now());

    assertThatThrownBy(() -> listeners().markParcel(event)).isInstanceOf(IllegalStateException.class);
    assertThat(sendingBack.factsOf(delivered).parcels()).containsExactly("DELIVERED true false");

    Placed none = new OrderWalk(database, transactions, states).at(OrderStatus.RTO, true, shopper.id(), Cancelling.ADMIN);
    var nothing = new OrderSentBack(none.id(), none.number(), none.shopper(), Instant.now());

    assertThatThrownBy(() -> listeners().markParcel(nothing)).isInstanceOf(IllegalStateException.class);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM shipping.shipments WHERE order_id = ?", Integer.class, none.id().value()))
        .isZero();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The listeners of an order that came back, with the shop's own services, called on the test's own thread. */
  private SentBackOrders listeners() {
    return listeners(ShippingApi.class, shop.getBean(ShippingApi.class));
  }

  /** The same, with one service whose method fails as if its database went away. */
  private <T> SentBackOrders listeners(Class<T> service, String failing) {
    return listeners(service, away(service, shop.getBean(service), failing));
  }

  /** The same, with this one service in place of the shop's. */
  private <T> SentBackOrders listeners(Class<T> service, T instead) {
    return new SentBackOrders(
        shop.getBean(OrderBook.class),
        shop.getBean(LatePaymentBook.class),
        shop.getBean(SentBackLines.class),
        pick(ShippingApi.class, service, instead),
        pick(InvoiceApi.class, service, instead),
        pick(InventoryApi.class, service, instead),
        pick(PaymentApi.class, service, instead),
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class));
  }

  private <S> S pick(Class<S> wanted, Class<?> service, Object instead) {
    return wanted.equals(service) ? wanted.cast(instead) : shop.getBean(wanted);
  }

  /** The service, but for the one method, which fails as if the database went away. */
  private static <T> T away(Class<T> service, T real, String failing) {
    return service.cast(
        Proxy.newProxyInstance(
            service.getClassLoader(),
            new Class<?>[] {service},
            (self, method, arguments) -> {
              if (method.getName().equals(failing)) {
                throw new DataAccessResourceFailureException("the database went away");
              }
              try {
                return method.invoke(real, arguments);
              } catch (InvocationTargetException failed) {
                throw failed.getCause();
              }
            }));
  }

  /**
   * The order's move to RTO, written as its rows alone with every unit back, and the event that it would publish. Its
   * moment is cut to microseconds, as the database keeps it.
   */
  private OrderSentBack sentBackQuietly(Placed order) {
    new OrderWalk(database, transactions, states).sendBackQuietly(order, Cancelling.ADMIN);
    Instant at =
        database
            .queryForObject(
                "SELECT at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RTO'",
                Timestamp.class,
                order.id().value())
            .toInstant();
    return new OrderSentBack(order.id(), order.number(), shopper.id(), at);
  }

  private Instant parcelSentBackAt(Placed order) {
    return database
        .queryForObject(
            "SELECT sent_back_at FROM shipping.shipments WHERE order_id = ?", Timestamp.class, order.id().value())
        .toInstant();
  }

  private long totalOf(Placed order) {
    return database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }
}
