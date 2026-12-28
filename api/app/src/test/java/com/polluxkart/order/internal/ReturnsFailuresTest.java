package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The emails of a return (#151) when the service that a listener calls fails after the move is saved, when an event
 * comes twice, and when its shopper left. The move stands, and the next try writes the one email. The moves are written
 * as their rows alone, so that only the listeners of this test get their events, on the test's own thread. The ids are
 * those of docs/design/test/issue-151-returns.md.
 */
@IntegrationTest
class ReturnsFailuresTest {

  private static final String WHY_NOT = "The seal is broken and the screen has a deep scratch.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Returning returning;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    returning = new Returning(shop, people, port);
    shopper = returning.cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    returning.tidyUp();
  }

  /** F1: the email of a return asked for meets a notification service that fails: it is written when tried again. */
  @Test
  void anEmailOfARequestThatFailedIsWrittenWhenTriedAgain() {
    Placed order = returning.deliveredInCash(shopper);
    OrderReturnRequested event = askedQuietly(order, "FAULTY");

    assertThatThrownBy(() -> listeners(failingNotification(), shoppers()).asked(event))
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(returning.factsOf(order).askedEmails()).isZero();
    assertThat(returning.factsOf(order).status()).as("the move stands").isEqualTo("RETURN_REQUESTED");

    listeners().asked(event);

    assertThat(returning.factsOf(order).askedEmails()).isOne();
    assertThat(returning.askedEmailOf(event.move()).text()).contains("because it does not work as it should.");
  }

  /** F2: the same for the email of a declined return, which keeps the admin's reason. */
  @Test
  void anEmailOfADeclineThatFailedIsWrittenWhenTriedAgain() {
    Placed order = returning.deliveredInCash(shopper);
    askedQuietly(order, "DAMAGED");
    OrderReturnDeclined event = declinedQuietly(order);

    assertThatThrownBy(() -> listeners(failingNotification(), shoppers()).declined(event))
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(returning.factsOf(order).declinedEmails()).isZero();

    listeners().declined(event);

    assertThat(returning.factsOf(order).declinedEmails()).isOne();
    assertThat(returning.declinedEmailOf(event.move()).text()).contains("Why: " + WHY_NOT + "\n");
  }

  /** F3: each listener that gets its event twice, the second time an hour later, writes one email. */
  @Test
  void aListenerThatGetsTheEventTwiceWritesOneEmail() {
    Placed order = returning.deliveredInCash(shopper);
    OrderReturnRequested asked = askedQuietly(order, "WRONG_ITEM");
    OrderReturnDeclined declined = declinedQuietly(order);
    ReturnEmails listeners = listeners();

    listeners.asked(asked);
    listeners.asked(
        new OrderReturnRequested(asked.order(), asked.number(), asked.shopper(), asked.at().plusSeconds(3600), asked.move()));
    listeners.declined(declined);
    listeners.declined(declined);

    Returning.Facts facts = returning.factsOf(order);
    assertThat(facts.askedEmails()).isOne();
    assertThat(facts.declinedEmails()).isOne();
  }

  /** F4: a shopper who deleted the account since is told nothing, and the listener succeeds. */
  @Test
  void aShopperWhoLeftIsToldNothing() {
    Placed order = returning.deliveredInCash(shopper);
    OrderReturnRequested asked = askedQuietly(order, "DAMAGED");
    OrderReturnDeclined declined = declinedQuietly(order);
    ShoppersApi gone =
        (ShoppersApi)
            Proxy.newProxyInstance(
                ShoppersApi.class.getClassLoader(),
                new Class<?>[] {ShoppersApi.class},
                (self, method, arguments) -> {
                  if (method.getName().equals("contactOf")) {
                    return null;
                  }
                  throw new AssertionError("only the contact is asked");
                });

    listeners(shop.getBean(NotificationApi.class), gone).asked(asked);
    listeners(shop.getBean(NotificationApi.class), gone).declined(declined);

    Returning.Facts facts = returning.factsOf(order);
    assertThat(facts.askedEmails()).isZero();
    assertThat(facts.declinedEmails()).isZero();
  }

  /**
   * F5: an event of a move that is no return asked for, or a decline without a reason, which only a mistake of the
   * code sends: it fails, and writes nothing.
   */
  @Test
  void anEventWithoutItsReasonIsAMistake() {
    Placed order = returning.deliveredInCash(shopper);
    UUID delivery = returning.movesTo(order, "DELIVERED").getFirst();
    var noRequest = new OrderReturnRequested(order.id(), order.number(), shopper.id(), Instant.now(), delivery);
    var noReason = new OrderReturnDeclined(order.id(), order.number(), shopper.id(), Instant.now(), delivery);

    assertThatThrownBy(() -> listeners().asked(noRequest)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> listeners().declined(noReason)).isInstanceOf(IllegalStateException.class);

    Returning.Facts facts = returning.factsOf(order);
    assertThat(facts.askedEmails()).isZero();
    assertThat(facts.declinedEmails()).isZero();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The listeners of returns, with the shop's own services, called on the test's own thread. */
  private ReturnEmails listeners() {
    return listeners(shop.getBean(NotificationApi.class), shoppers());
  }

  private ReturnEmails listeners(NotificationApi notification, ShoppersApi shoppers) {
    return new ReturnEmails(
        shop.getBean(OrderBook.class), shop.getBean(ReturnRequests.class), shoppers, notification);
  }

  private ShoppersApi shoppers() {
    return shop.getBean(ShoppersApi.class);
  }

  /** The notification service, whose every send fails as if its database went away. */
  private NotificationApi failingNotification() {
    NotificationApi real = shop.getBean(NotificationApi.class);
    return (NotificationApi)
        Proxy.newProxyInstance(
            NotificationApi.class.getClassLoader(),
            new Class<?>[] {NotificationApi.class},
            (self, method, arguments) -> {
              if (method.getName().equals("send")) {
                throw new DataAccessResourceFailureException("the database went away");
              }
              try {
                return method.invoke(real, arguments);
              } catch (InvocationTargetException failed) {
                throw failed.getCause();
              }
            });
  }

  /**
   * The order's return asked for by an admin, written as its rows alone with this reason, and the event that it would
   * publish. Its moment is cut to microseconds, as the database keeps it.
   */
  private OrderReturnRequested askedQuietly(Placed order, String reason) {
    UUID move =
        new TransactionTemplate(transactions)
            .execute(
                status -> {
                  UUID id =
                      database.queryForObject(
                          """
                          INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, move_key, at)
                          VALUES (?, 'DELIVERED', 'RETURN_REQUESTED', 'ADMIN', ?, ?, ?) RETURNING id
                          """,
                          UUID.class,
                          order.id().value(),
                          returning.admin.id(),
                          UUID.randomUUID(),
                          Timestamp.from(Instant.now()));
                  database.update(
                      "INSERT INTO orders.return_requests (move_id, order_id, reason) VALUES (?, ?, ?)",
                      id,
                      order.id().value(),
                      reason);
                  return id;
                });
    return new OrderReturnRequested(order.id(), order.number(), shopper.id(), atOf(move), move);
  }

  /** The order's return declined by an admin with {@link #WHY_NOT}, written as its row alone, and its event. */
  private OrderReturnDeclined declinedQuietly(Placed order) {
    UUID move =
        database.queryForObject(
            """
            INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
            VALUES (?, 'RETURN_REQUESTED', 'DELIVERED', 'ADMIN', ?, ?, ?, ?) RETURNING id
            """,
            UUID.class,
            order.id().value(),
            returning.admin.id(),
            WHY_NOT,
            UUID.randomUUID(),
            Timestamp.from(Instant.now()));
    return new OrderReturnDeclined(order.id(), order.number(), shopper.id(), atOf(move), move);
  }

  private Instant atOf(UUID move) {
    return database
        .queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
        .toInstant();
  }
}
