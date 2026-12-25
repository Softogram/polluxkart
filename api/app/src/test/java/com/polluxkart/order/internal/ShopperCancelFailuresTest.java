package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static com.polluxkart.payment.internal.RefundJob.A_SECOND;
import static com.polluxkart.payment.internal.RefundJob.LEASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.payment.internal.RefundJob;
import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * What follows a shopper's cancel (#137) when something fails after the cancel is saved, or comes twice. The refund
 * is never lost and never made twice. The ids are those of
 * docs/design/test/issue-137-shopper-cancels-before-packing.md.
 */
@IntegrationTest
@Import(ShopperCancelFailuresTest.Doubles.class)
class ShopperCancelFailuresTest {

  /** Longer than the shop waits for an answer of Razorpay in the tests, 2 seconds. */
  private static final int LONGER_THAN_THE_SHOP_WAITS = 3_000;

  /** How many of the next refunds payment refuses, as if its database were away. */
  static final AtomicInteger REFUSALS = new AtomicInteger();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private FailedEventPublications failed;

  private Cancelling cancelling;
  private Shopper shopper;
  private RefundJob job;

  /** The listeners of a cancel, called here on the test's own thread, as a second delivery of their event. */
  private CancelledOrders listeners;

  @BeforeEach
  void aShopperAndAJobThatTookWhatOthersLeft() {
    cancelling = new Cancelling(shop, people, port);
    shopper = cancelling.shopper();
    job = new RefundJob(shop);
    job.takeWhatOthersLeft();
    listeners =
        new CancelledOrders(
            shop.getBean(OrderBook.class),
            shop.getBean(LatePaymentBook.class),
            shop.getBean(InventoryApi.class),
            shop.getBean(PaymentApi.class),
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class));
  }

  @AfterEach
  void mended() {
    REFUSALS.set(0);
    RazorpayStandIn.answerAgain();
    job.mendAll();
    cancelling.tidyUp();
  }

  /** F1: the refund fails after the cancel is saved: the cancel stands, and the refund comes when it is tried again. */
  @Test
  void aRefundThatFailedAfterTheCancelIsMadeWhenItIsTriedAgain() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    REFUSALS.set(1);

    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    Facts waiting = cancelling.factsOf(order);
    assertThat(waiting)
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "CAPTURED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED SHOPPER"),
                List.of(),
                1));
    assertThat(statusOf("order.refund_cancelled_order", order)).as("kept to be tried again").isEqualTo("FAILED");
    assertThat(REFUSALS.get()).isZero();

    // As the job event_retry hands it to its listener again.
    UUID event = publicationOf("order.refund_cancelled_order", order);
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            // It takes the oldest ones first and filters after that, and other tests leave many behind.
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(publication -> publication.getIdentifier().equals(event)));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> "COMPLETED".equals(statusOf("order.refund_cancelled_order", order)));

    long total = totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                waiting.moves(),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** F2: the refund's event comes twice: the same refund, and Razorpay is asked once. */
  @Test
  void aRefundsEventThatComesTwiceMakesOneRefund() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);
    Facts cancelled = cancelling.factsOf(order);

    listeners.refund(eventOf(order));

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.refunds()).hasSize(1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** F3, F4: the email's event and the release's event come twice: one email, and the unit goes back once. */
  @Test
  void theEmailAndTheReleaseThatComeTwiceHappenOnce() {
    Placed order = cancelling.inCash(shopper);
    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);
    Facts cancelled = cancelling.factsOf(order);
    int held = cancelling.held();
    int movements = releasesOf(order);

    listeners.tell(eventOf(order));
    listeners.release(eventOf(order));

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.emails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(releasesOf(order)).isEqualTo(movements).isOne();
  }

  /**
   * F6: the move fails after the waiting order was marked unpaid, as when the database goes away between the two. The
   * mark goes back with it, so the order still waits for its payment, and a payment that comes can still confirm it.
   */
  @Test
  void aCancelWhoseMoveFailsLeavesTheWaitingOrderAsItWas() {
    Placed waiting = cancelling.waiting(shopper);
    Facts before = cancelling.factsOf(waiting);
    PlatformTransactionManager transactions = shop.getBean(PlatformTransactionManager.class);
    OrderStates failing =
        new OrderStates(null, null, null, transactions) {
          @Override
          public Moved move(Move asked) {
            throw new DataAccessResourceFailureException("the database went away");
          }
        };
    Cancellations cancellations =
        new Cancellations(
            shop.getBean(ShopperOrders.class),
            shop.getBean(OrderPayments.class),
            shop.getBean(OrderBook.class),
            failing,
            transactions);

    assertThatThrownBy(
            () -> cancellations.cancel(shopper.id(), waiting.number(), OrderStatus.PENDING_PAYMENT, UUID.randomUUID()))
        .isInstanceOf(DataAccessResourceFailureException.class);

    assertThat(cancelling.factsOf(waiting)).isEqualTo(before);
    assertThat(before.payment()).isEqualTo("AWAITING");
    // And the shopper's own cancel, sent again, goes through.
    assertCancelled(cancel(shopper, waiting, "PENDING_PAYMENT", UUID.randomUUID()), waiting);
  }

  /** F5: Razorpay answers the refund after the shop stopped waiting: payment's job finds it, and asks no second one. */
  @Test
  void aRefundAnsweredLateIsFoundAndNotAskedAgain() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    RazorpayStandIn.fault("POST", "/v1/payments/*/refund", Map.of("delay_ms", LONGER_THAN_THE_SHOP_WAITS, "times", 1));

    assertCancelled(cancel(shopper, order, "CONFIRMED", UUID.randomUUID()), order);

    assertThat(cancelling.factsOf(order).refunds()).containsExactly(totalOf(order) + " REQUESTED CANCELLED");
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> RazorpayStandIn.refunds(paid.razorpayPayment()).size() == 1);
    job.runAt(requestedAtOf(order).plus(LEASE).plus(A_SECOND));

    assertThat(job.refundsAskedOf(paid.razorpayPayment())).as("found, so not asked for again").isZero();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    Facts facts = cancelling.factsOf(order);
    assertThat(facts.payment()).isEqualTo("REFUNDED");
    assertThat(facts.refunds()).containsExactly(totalOf(order) + " PROCESSED CANCELLED");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** The event of the order's cancel, as the listeners got it. */
  private OrderCancelled eventOf(Placed order) {
    UUID move = cancelling.cancelOf(order);
    Instant at =
        database
            .queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
            .toInstant();
    return new OrderCancelled(order.id(), order.number(), order.shopper(), at, "CONFIRMED", move, "SHOPPER");
  }

  private UUID publicationOf(String listener, Placed order) {
    return database.queryForObject(
        "SELECT id FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        UUID.class,
        listener,
        "%" + order.id().value() + "%");
  }

  private String statusOf(String listener, Placed order) {
    return database.queryForObject(
        "SELECT status FROM platform.event_publication WHERE id = ?", String.class, publicationOf(listener, order));
  }

  private int releasesOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_movements WHERE order_id = ? AND reason = 'RELEASE'",
        Integer.class,
        order.id().value());
  }

  private long totalOf(Placed order) {
    return database.queryForObject(
        "SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }

  private Instant requestedAtOf(Placed order) {
    return database
        .queryForObject(
            "SELECT requested_at FROM payment.refunds WHERE order_id = ?", Timestamp.class, order.id().value())
        .toInstant();
  }

  /** Payment as it is, except that it refuses the next refunds that {@link #REFUSALS} counts. */
  static class Doubles {

    @Bean
    @Primary
    PaymentApi refusingPayments(@Qualifier("payments") PaymentApi real) {
      return new PaymentApi() {
        @Override
        public StartedPayment start(StartPayment command) {
          return real.start(command);
        }

        @Override
        public NextAttempt nextAttempt(OrderId order) {
          return real.nextAttempt(order);
        }

        @Override
        public VerifiedPayment verify(VerifyPayment command) {
          return real.verify(command);
        }

        @Override
        public MoneyOfOrder moneyOf(OrderId order) {
          return real.moneyOf(order);
        }

        @Override
        public List<PaymentCaptured> taken(OrderId order) {
          return real.taken(order);
        }

        @Override
        public RefundAnswer refund(RefundPayment command) {
          if (REFUSALS.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new DataAccessResourceFailureException("payment's database is away");
          }
          return real.refund(command);
        }
      };
    }
  }
}
