package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Accepting.assertAccepted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.internal.Accepting.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionSystemException;

/**
 * What follows an accepted return (#401) when a service that a listener calls fails after the move is saved, or when
 * an event comes twice, and the accept itself when its transaction fails at its end. The move stands, and the next try
 * does what is left once: one credit note, one return of the units, one refund and one email. Except in F4, the move is
 * written as its rows alone, so that only the listeners of this test get its event, on the test's own thread. The ids
 * are those of docs/design/test/issue-401-accept-returns.md.
 */
@IntegrationTest
class ReturnAcceptFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    accepting = new Accepting(shop, people, port);
    cancelling = accepting.cancelling;
    shopper = cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    accepting.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** F1: the credit note's listener meets an invoice service that fails: the credit note comes when it is tried again. */
  @Test
  void aCreditNoteThatFailedIsIssuedWhenItIsTriedAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReturned event = acceptedQuietly(order);
    ReturnedOrders failing = listeners(InvoiceApi.class, "issueCreditNote");

    assertThatThrownBy(() -> failing.credit(event)).isInstanceOf(DataAccessResourceFailureException.class);
    Facts waiting = accepting.factsOf(order);
    assertThat(waiting.status()).isEqualTo("RETURNED");
    assertThat(waiting.creditNotes()).isEmpty();

    listeners().credit(event);
    listeners().credit(event);

    assertThat(accepting.factsOf(order).creditNotes()).containsExactly("RETURNED");
  }

  /** F2: the listener of the units meets an inventory that fails: they go back on sale once, when it is tried again. */
  @Test
  void unitsThatFailedToGoBackGoBackOnceWhenTriedAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReturned event = acceptedQuietly(order);
    int onHand = accepting.onHand(cancelling.sku());
    ReturnedOrders failing = listeners(InventoryApi.class, "takeBack");

    assertThatThrownBy(() -> failing.restock(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(accepting.factsOf(order).stock()).isEqualTo("CONSUMED");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand);

    listeners().restock(event);
    listeners().restock(event);

    Facts facts = accepting.factsOf(order);
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.unitsBack()).containsExactly(cancelling.sku() + " 1");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand + 1);
  }

  /**
   * F3: the refund's listener meets a payment service that fails after it asked for the refund: the next try asks
   * with the same key, and makes no second refund.
   */
  @Test
  void aRefundThatFailedAfterItWasAskedIsNotMadeTwice() {
    Paid paid = accepting.askedAndPaid(shopper);
    Placed order = paid.order();
    OrderReturned event = acceptedQuietly(order);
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

    long total = accepting.totalOf(order);
    assertThat(accepting.factsOf(order).refunds()).containsExactly(total + " PROCESSED RETURNED");
    assertThat(accepting.factsOf(order).payment()).isEqualTo("REFUNDED");
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order)).containsExactly(ReturnedOrders.keyOf(order.id(), paid.attempt()));
  }

  /**
   * F4: every listener gets the event of a real accept twice, the second time an hour later: one credit note, one
   * movement, one refund and one email.
   */
  @Test
  void everyListenerThatGetsTheEventTwiceActsOnce() {
    Paid paid = accepting.askedAndPaid(shopper);
    Placed order = paid.order();
    Instant at =
        Instant.parse(
            assertAccepted(accepting.allBack(order, UUID.randomUUID()), order).required("returnedAt").asString());
    Facts once = accepting.factsOf(order);
    var later = new OrderReturned(order.id(), order.number(), shopper.id(), at.plusSeconds(3600));
    ReturnedOrders listeners = listeners();

    listeners.credit(later);
    listeners.restock(later);
    listeners.refund(later);
    listeners.tell(later);

    assertThat(accepting.factsOf(order)).isEqualTo(once);
    assertThat(once.creditNotes()).hasSize(1);
    assertThat(once.unitsBack()).hasSize(1);
    assertThat(once.refunds()).hasSize(1);
    assertThat(once.emails()).isOne();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /**
   * F5: the listener of the units gets an order whose reservation came back undelivered, which only a mistake of the
   * code makes: it writes nothing, says so in an error line, and fails not, so it is not tried again for ever.
   */
  @Test
  void unitsThatCameBackAnotherWayAreNotTakenBackAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReturned event = acceptedQuietly(order);
    ReservationId reservation = reservationOf(order);
    SkuId sku = new SkuId(UUID.fromString(cancelling.sku()));
    shop.getBean(InventoryApi.class).sendBack(reservation, List.of(new UnitsBack(sku, 0)));
    int onHand = accepting.onHand(cancelling.sku());

    listeners().restock(event);

    Facts facts = accepting.factsOf(order);
    assertThat(facts.stock()).isEqualTo("SENT_BACK");
    assertThat(facts.unitsBack()).isEmpty();
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand);
  }

  /**
   * F7: the transaction of an accept fails at its end, after the move, the record of the check and the cash owed were
   * written: nothing of them stays, and no event was published. The same key is accepted afterwards.
   */
  @Test
  void anAcceptWhoseTransactionFailsLeavesNothing() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts before = accepting.factsOf(order);
    UserId admin = new UserId(accepting.admin.id());
    UUID key = UUID.randomUUID();

    assertThatThrownBy(
            () ->
                returns(new FailingAtTheEnd(transactions))
                    .accept(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, key))
        .isInstanceOf(TransactionSystemException.class);

    assertThat(accepting.factsOf(order)).isEqualTo(before);
    assertThat(before.payment()).isEqualTo("COD_COLLECTED");
    assertThat(before.checked()).isEmpty();
    assertThat(cancelling.published("order.credit_returned_order", order)).isZero();
    assertThat(cancelling.published("order.order_returned_email", order)).isZero();

    returns(transactions).accept(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, key);

    Facts after = accepting.factsOf(order);
    assertThat(after.payment()).isEqualTo("REFUND_PENDING");
    assertThat(after.checked()).containsExactly("1 1");
    assertThat(after.emails()).isOne();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The listeners of an accepted return, with the shop's own services, called on the test's own thread. */
  private ReturnedOrders listeners() {
    return listeners(InvoiceApi.class, shop.getBean(InvoiceApi.class));
  }

  /** The same, with one service whose method fails as if its database went away. */
  private <T> ReturnedOrders listeners(Class<T> service, String failing) {
    return listeners(service, away(service, shop.getBean(service), failing));
  }

  /** The same, with this one service in place of the shop's. */
  private <T> ReturnedOrders listeners(Class<T> service, T instead) {
    return new ReturnedOrders(
        shop.getBean(OrderBook.class),
        shop.getBean(LatePaymentBook.class),
        shop.getBean(ReturnedLines.class),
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

  /** The admin's action of returns, as the shop builds it, with these transactions. */
  private AdminReturns returns(PlatformTransactionManager with) {
    return new AdminReturns(
        shop.getBean(OrderBook.class),
        shop.getBean(ReturnRequests.class),
        shop.getBean(ReturnedLines.class),
        shop.getBean(ReturnWindows.class),
        states,
        with);
  }

  /**
   * The order's accept, written as its rows alone with every unit back and its cash owed, and the event that it would
   * publish. Its moment is cut to microseconds, as the database keeps it.
   */
  private OrderReturned acceptedQuietly(Placed order) {
    new OrderWalk(database, transactions, states).acceptQuietly(order, Cancelling.ADMIN);
    Instant at =
        database
            .queryForObject(
                "SELECT at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'RETURNED'",
                Timestamp.class,
                order.id().value())
            .toInstant();
    return new OrderReturned(order.id(), order.number(), shopper.id(), at);
  }

  private ReservationId reservationOf(Placed order) {
    return new ReservationId(
        database.queryForObject(
            "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order.id().value()));
  }

  /**
   * The shop's transactions, but a transaction of the caller's ends undone, as if the database went away at its very
   * end: everything that it wrote is gone, and the caller is told.
   */
  private static final class FailingAtTheEnd implements PlatformTransactionManager {

    private final PlatformTransactionManager real;

    FailingAtTheEnd(PlatformTransactionManager real) {
      this.real = real;
    }

    @Override
    public TransactionStatus getTransaction(@Nullable TransactionDefinition definition) {
      return real.getTransaction(definition);
    }

    @Override
    public void commit(TransactionStatus status) {
      real.rollback(status);
      throw new TransactionSystemException("the database went away at the end of the transaction");
    }

    @Override
    public void rollback(TransactionStatus status) {
      real.rollback(status);
    }
  }
}
