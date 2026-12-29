package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.PayingBack.UPI_ID;
import static com.polluxkart.order.internal.PayingBack.UPI_REFERENCE;
import static com.polluxkart.order.internal.PayingBack.assertPaidBack;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.PayingBack.Facts;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.time.Clock;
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
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What follows a payback of cash (#402) when the email's service fails, or when an event comes twice, and the record
 * itself when its transaction fails at its end. The payback stands, and the next try writes one email. Except in F2,
 * the payback is written as its rows alone, so that only the listener of this test gets its event, on the test's own
 * thread. The ids are those of docs/design/test/issue-402-cash-paid-back.md.
 */
@IntegrationTest
class CashPaybackFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private AccountDeletionApi accounts;

  private PayingBack paying;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    paying = new PayingBack(shop, people, port);
    shopper = paying.cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    paying.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** F1: the email's listener meets a notification service that fails: the payback stays, and the next try writes one. */
  @Test
  void anEmailThatFailedIsWrittenOnceWhenTriedAgain() {
    Placed order = paying.owed(shopper);
    CashPaidBack event = paidBackQuietly(order);
    NotificationApi away = away(NotificationApi.class, shop.getBean(NotificationApi.class), "send");

    assertThatThrownBy(() -> listeners(away).tell(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(paying.emailsOf(order)).isZero();
    assertThat(paying.paybacksOf(order)).containsExactly(paying.upiPayback(order));
    assertThat(paymentOf(order)).isEqualTo("REFUNDED");

    listeners().tell(event);
    listeners().tell(event);

    assertThat(paying.emailsOf(order)).isOne();
    assertThat(paying.emailOf(order).text()).contains("The bank's reference of the payment is " + UPI_REFERENCE + ".");
  }

  /**
   * F2: the email's listener gets the event of a real payback twice: one email. The forgetting's listener gets the
   * deletion of the account twice: it forgets once, and the second time finds nothing more.
   */
  @Test
  void everyListenerThatGetsItsEventTwiceActsOnce() {
    Placed order = paying.owed(shopper);
    assertPaidBack(paying.byUpi(order, UUID.randomUUID()), order);
    Facts once = paying.factsOf(order);

    listeners().tell(new CashPaidBack(order.id()));

    assertThat(paying.factsOf(order)).isEqualTo(once);
    assertThat(once.emails()).isOne();

    accounts.delete(shopper.id());
    paying.factsOf(order);
    Instant forgotten = forgottenAt(order);
    assertThat(forgotten).as("forgotten by the shop's own listener").isNotNull();

    listeners().forget(new AccountDeleted(shopper.id(), Instant.now()));

    assertThat(forgottenAt(order)).as("forgotten once").isEqualTo(forgotten);
    assertThat(paying.paybacksOf(order)).singleElement().asString().endsWith(" true");
  }

  /**
   * F4: the transaction of a payback fails at its end, after the record, the payment and the events were written:
   * nothing of them stays. The same key records it afterwards.
   */
  @Test
  void aPaybackWhoseTransactionFailsLeavesNothing() {
    Placed order = paying.owed(shopper);
    Facts before = paying.factsOf(order);
    UserId admin = new UserId(paying.admin.id());
    UUID key = UUID.randomUUID();
    var asked = new PaybackAsked(new Money(paying.totalOf(order)), PaybackWay.UPI, UPI_ID, null, null, UPI_REFERENCE);

    assertThatThrownBy(() -> paybacks(new FailingAtTheEnd(transactions)).record(admin, order.number(), asked, key))
        .isInstanceOf(TransactionSystemException.class);

    assertThat(paying.factsOf(order)).isEqualTo(before);
    assertThat(before.payment()).isEqualTo("REFUND_PENDING");
    assertThat(before.paybacks()).isEmpty();
    assertThat(paying.cancelling.published("order.cash_paid_back_email", order)).isZero();

    paybacks(transactions).record(admin, order.number(), asked, key);

    Facts after = paying.factsOf(order);
    assertThat(after.payment()).isEqualTo("REFUNDED");
    assertThat(after.paybacks()).containsExactly(paying.upiPayback(order));
    assertThat(after.audits()).isOne();
    assertThat(after.emails()).isOne();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The listeners of a payback, with the shop's own services, called on the test's own thread. */
  private PaidBackCash listeners() {
    return listeners(shop.getBean(NotificationApi.class));
  }

  /** The same, with this notification service in place of the shop's. */
  private PaidBackCash listeners(NotificationApi notification) {
    return new PaidBackCash(
        shop.getBean(OrderBook.class),
        shop.getBean(CashPaybackBook.class),
        shop.getBean(CashPaybacks.class),
        shop.getBean(ShoppersApi.class),
        notification);
  }

  /** The admin's action of paybacks, as the shop builds it, with these transactions. */
  private CashPaybacks paybacks(PlatformTransactionManager with) {
    return new CashPaybacks(
        shop.getBean(OrderBook.class), shop.getBean(CashPaybackBook.class), shop, shop.getBean(Clock.class), with);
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
   * The order's payback by UPI, written as its rows alone, as CashPaybacks writes them under the order's lock, and the
   * event that it would publish.
   */
  private CashPaidBack paidBackQuietly(Placed order) {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              database.queryForObject(
                  "SELECT id FROM orders.orders WHERE id = ? FOR UPDATE", UUID.class, order.id().value());
              database.update(
                  """
                  INSERT INTO orders.cash_paybacks (order_id, payback_key, amount_paise, way, upi_id, reference,
                                                    paid_back_by, paid_back_at)
                  VALUES (?, gen_random_uuid(), ?, 'UPI', ?, ?, ?, ?)
                  """,
                  order.id().value(),
                  paying.totalOf(order),
                  UPI_ID,
                  UPI_REFERENCE,
                  paying.admin.id(),
                  Timestamp.from(Instant.now()));
              database.update("UPDATE orders.orders SET payment_status = 'REFUNDED' WHERE id = ?", order.id().value());
            });
    return new CashPaidBack(order.id());
  }

  private Instant forgottenAt(Placed order) {
    Timestamp at =
        database.queryForObject(
            "SELECT forgotten_at FROM orders.cash_paybacks WHERE order_id = ?", Timestamp.class, order.id().value());
    return at == null ? null : at.toInstant();
  }

  private String paymentOf(Placed order) {
    return database.queryForObject(
        "SELECT payment_status FROM orders.orders WHERE id = ?", String.class, order.id().value());
  }
}
