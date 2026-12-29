package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Replacing.Facts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.Replacements;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What follows a replacement (#403) when a service that a listener calls fails after the move is saved, or when an
 * event comes twice or too late, and the replacement itself when its transaction or the return of its units fails.
 * The move stands, and the next try does what is left once: one commit of the replacement's units, one return of the
 * units that came back, and one email. Except where it says so, the move is written as its rows alone, so that only
 * the listeners of this test get its event, on the test's own thread. The ids are those of
 * docs/design/test/issue-403-replacement.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReplacementFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;

  private Replacing replacing;
  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminAndACourier() {
    replacing = new Replacing(shop, people, port);
    accepting = replacing.accepting;
    cancelling = replacing.cancelling;
    shopper = cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    replacing.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** F1: the listener that keeps the units held meets an inventory that fails: they are committed when it is tried again. */
  @Test
  void unitsThatFailedToStayHeldAreCommittedWhenTriedAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReplacementDue event = replacedQuietly(order);
    ReplacementsDue failing = listeners(InventoryApi.class, "commit");

    assertThatThrownBy(() -> failing.hold(event)).isInstanceOf(DataAccessResourceFailureException.class);
    Facts waiting = replacing.factsOf(order);
    assertThat(waiting.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(waiting.replacement()).isEqualTo("ACTIVE");

    listeners().hold(event);
    listeners().hold(event);

    assertThat(replacing.factsOf(order).replacement()).isEqualTo("COMMITTED");
  }

  /** F2: the listener of the units that came back meets an inventory that fails: they go back on sale once, later. */
  @Test
  void unitsThatFailedToGoBackGoBackOnceWhenTriedAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReplacementDue event = replacedQuietly(order);
    int onHand = accepting.onHand(cancelling.sku());
    ReplacementsDue failing = listeners(InventoryApi.class, "takeBack");

    assertThatThrownBy(() -> failing.restock(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(replacing.factsOf(order).stock()).isEqualTo("CONSUMED");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand);

    listeners().restock(event);
    listeners().restock(event);

    Facts facts = replacing.factsOf(order);
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.unitsBack()).containsExactly(cancelling.sku() + " 1");
    assertThat(accepting.onHand(cancelling.sku())).isEqualTo(onHand + 1);
  }

  /** F3: the email's listener meets a notification service that fails: the email is written once, when tried again. */
  @Test
  void anEmailThatFailedIsWrittenOnceWhenTriedAgain() {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReplacementDue event = replacedQuietly(order);
    ReplacementsDue failing = listeners(NotificationApi.class, "send");

    assertThatThrownBy(() -> failing.tell(event)).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(replacing.emailsOf(order)).isZero();

    listeners().tell(event);
    listeners().tell(event);

    assertThat(replacing.emailsOf(order)).isOne();
  }

  /**
   * F4: every listener that gets the event of a replacement made through the address a second time, later, changes
   * nothing more.
   */
  @Test
  void everyListenerThatGetsTheEventTwiceActsOnce() {
    Placed order = accepting.askedAndPaid(shopper).order();
    Instant at =
        Instant.parse(
            Replacing.assertReplaced(replacing.allBack(order, UUID.randomUUID()), order)
                .required("acceptedAt")
                .asString());
    Facts once = replacing.factsOf(order);
    int held = cancelling.held();
    var later = new OrderReplacementDue(order.id(), order.number(), shopper.id(), at.plusSeconds(3600));
    ReplacementsDue listeners = listeners();

    listeners.hold(later);
    listeners.restock(later);
    listeners.tell(later);

    assertThat(replacing.factsOf(order)).isEqualTo(once);
    assertThat(once.replacement()).isEqualTo("COMMITTED");
    assertThat(once.unitsBack()).hasSize(1);
    assertThat(once.emails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held);
  }

  /**
   * F5: the listener that keeps the units held comes after the sweeper gave them back: it writes the error line for
   * the alarm, holds nothing, and fails not, so it is not tried again for ever.
   */
  @Test
  void aCommitThatComesTooLateSaysSo(CapturedOutput output) {
    Placed order = accepting.askedInCashCollected(shopper);
    OrderReplacementDue event = replacedQuietly(order);
    ReservationId held =
        shop.getBean(Replacements.class).of(order.id()).orElseThrow().reservation();
    // As the sweeper does to an active reservation past its hold (#124).
    shop.getBean(InventoryApi.class).release(held);

    listeners().hold(event);

    assertThat(replacing.factsOf(order).replacement()).isEqualTo("RELEASED");
    assertThat(Logs.withEvent(output, "replacement_lost_its_stock"))
        .anySatisfy(
            line -> {
              assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString());
              assertThat(line.path("reservationId").asString()).isEqualTo(held.value().toString());
            });
  }

  /**
   * F6: the transaction of a replacement fails at its end, after the move, the record of the check and the
   * replacement were written: nothing of them stays, no event was published, and the units held for it went back. The
   * press is over: its key is told so, and a new press is accepted.
   */
  @Test
  void aReplacementWhoseTransactionFailsLeavesNothing() {
    Placed order = accepting.askedInCashCollected(shopper);
    Facts before = replacing.factsOf(order);
    int held = cancelling.held();
    UserId admin = new UserId(accepting.admin.id());
    UUID key = UUID.randomUUID();

    assertThatThrownBy(
            () ->
                replacements(new FailingAtTheEnd(transactions), shop.getBean(InventoryApi.class))
                    .replace(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, key))
        .isInstanceOf(TransactionSystemException.class);

    assertThat(replacing.factsOf(order)).isEqualTo(before);
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(replacing.reservationsOf(order)).containsExactly("CONSUMED", "RELEASED");
    assertThat(cancelling.published("order.hold_replacement_stock", order)).isZero();
    assertThat(cancelling.published("order.replacement_due_email", order)).isZero();
    AdminReplacements again = replacements(transactions, shop.getBean(InventoryApi.class));
    assertThatThrownBy(() -> again.replace(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, key))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode().code()).isEqualTo("order_status_changed"));

    again.replace(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, UUID.randomUUID());

    Facts after = replacing.factsOf(order);
    assertThat(after.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(after.replacement()).isEqualTo("COMMITTED");
    assertThat(after.emails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held + 1);
  }

  /**
   * F7: a refused replacement whose units inventory cannot give back at once is still told why it was refused, and
   * its units stay held only until their hold ends, when the sweeper gives them back (#124).
   */
  @Test
  void aRefusalWhoseUnitsCannotGoBackAtOnceIsStillAnswered(CapturedOutput output) {
    Placed order = accepting.askedInCash(shopper);
    UserId admin = new UserId(accepting.admin.id());
    InventoryApi failing = away(InventoryApi.class, shop.getBean(InventoryApi.class), "release");

    assertThatThrownBy(
            () ->
                replacements(transactions, failing)
                    .replace(admin, order.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, UUID.randomUUID()))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode().code()).isEqualTo("cash_not_recorded"));

    assertThat(replacing.reservationsOf(order)).containsExactly("CONSUMED", "ACTIVE");
    assertThat(replacing.factsOf(order).status()).isEqualTo("RETURN_REQUESTED");
    assertThat(Logs.withEvent(output, "replacement_stock_not_given_back"))
        .anySatisfy(line -> assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString()));
    assertThat(
            database.queryForObject(
                "SELECT held_until < now() + interval '31 minutes' FROM inventory.stock_reservations"
                    + " WHERE order_id = ? AND status = 'ACTIVE'",
                Boolean.class,
                order.id().value()))
        .as("held for 30 minutes, then the sweeper gives it back")
        .isTrue();
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The listeners of a replacement, with the shop's own services, called on the test's own thread. */
  private ReplacementsDue listeners() {
    return listeners(InventoryApi.class, shop.getBean(InventoryApi.class));
  }

  /** The same, with one service whose method fails as if its database went away. */
  private <T> ReplacementsDue listeners(Class<T> service, String failing) {
    return listeners(service, away(service, shop.getBean(service), failing));
  }

  /** The same, with this one service in place of the shop's. */
  private <T> ReplacementsDue listeners(Class<T> service, T instead) {
    return new ReplacementsDue(
        shop.getBean(OrderBook.class),
        shop.getBean(ReturnedLines.class),
        shop.getBean(Replacements.class),
        pick(InventoryApi.class, service, instead),
        shop.getBean(ShoppersApi.class),
        pick(NotificationApi.class, service, instead));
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

  /** The admin's action of replacements, as the shop builds it, with these transactions and this inventory. */
  private AdminReplacements replacements(PlatformTransactionManager with, InventoryApi inventory) {
    return new AdminReplacements(
        shop.getBean(OrderBook.class),
        shop.getBean(ReturnRequests.class),
        shop.getBean(ReturnedLines.class),
        shop.getBean(Replacements.class),
        states,
        inventory,
        with);
  }

  /**
   * The order's replacement, written as its rows alone with every unit back and its units held by a reservation of
   * their own, and the event that it would publish. Its moment is cut to microseconds, as the database keeps it.
   */
  private OrderReplacementDue replacedQuietly(Placed order) {
    SkuId sku = new SkuId(UUID.fromString(cancelling.sku()));
    Reservation reserved =
        shop.getBean(InventoryApi.class)
            .reserve(new ReserveStock(UUID.randomUUID(), order.id(), List.of(new ReserveStock.Line(sku, 1)), 30));
    ReservationId held = Objects.requireNonNull(reserved.id());
    UUID admin = accepting.admin.id();
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              UUID move =
                  database.queryForObject(
                      """
                      INSERT INTO orders.order_status_history
                             (order_id, from_status, to_status, actor, actor_id, note, move_key, at)
                      VALUES (?, 'RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', ?, NULL, ?, ?)
                      RETURNING id
                      """,
                      UUID.class,
                      order.id().value(),
                      admin,
                      UUID.randomUUID(),
                      Timestamp.from(Instant.now()));
              database.update(
                  """
                  INSERT INTO orders.returned_lines (order_id, position, units_back)
                  SELECT order_id, position, quantity FROM orders.order_items WHERE order_id = ?
                  """,
                  order.id().value());
              database.update(
                  "INSERT INTO orders.replacements (order_id, move_id, reservation_id) VALUES (?, ?, ?)",
                  order.id().value(),
                  move,
                  held.value());
            });
    Instant at =
        database
            .queryForObject(
                "SELECT at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'REPLACEMENT_DUE'",
                Timestamp.class,
                order.id().value())
            .toInstant();
    return new OrderReplacementDue(order.id(), order.number(), shopper.id(), at);
  }
}
