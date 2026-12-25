package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Reservation;
import com.polluxkart.inventory.api.ReservationOutcome;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Late.Open;
import com.polluxkart.order.internal.Late.Settled;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payments that come late (#144), many at once: the same event delivered again and ten times together, a late payment
 * racing another shopper's order for the last unit, two late payments of one order, and a shopper's cancel whose
 * refund meets a late payment's. Never kept and given back both, never neither, and never stock below zero. The ids
 * are those of docs/design/test/issue-144-late-payment-capture.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class LatePaymentRacesTest {

  private static final int AT_ONCE = 10;
  private static final int ROUNDS = 10;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private InventoryApi inventory;
  @Autowired private PaymentApi payments;
  @Autowired private LatePayments latePayments;
  @Autowired private FailedEventPublications failed;

  private Late late;
  private Cancelling cancelling;
  private Shopper shopper;
  private ExecutorService threads;

  /** The listener of a capture, called here on the test's own threads, as more deliveries of its event. */
  private PaidOrders listener;

  @BeforeEach
  void aShopperInLucknowAndAJobThatTookWhatOthersLeft() {
    late = new Late(shop, people, port);
    cancelling = late.cancelling;
    shopper = late.shopper();
    late.expiring.takeWhatOthersLeft();
    threads = Executors.newFixedThreadPool(AT_ONCE + 1);
    listener =
        new PaidOrders(
            shop.getBean(OrderBook.class),
            shop.getBean(OrderStates.class),
            inventory,
            latePayments,
            shop.getBean(PlatformTransactionManager.class));
  }

  @AfterEach
  void asANewShopHasIt() {
    threads.shutdownNow();
    late.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** R1: the capture of a revived order delivered once more: nothing changes. */
  @Test
  void aKeptPaymentDeliveredAgainChangesNothing() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    late.pays(open);
    UUID attempt = late.attemptOf(order, 1);
    Facts kept = cancelling.factsOf(order);
    int free = cancelling.free();

    listener.on(late.capturedOf(order, attempt));
    latePayments.settle(late.capturedOf(order, attempt));

    assertThat(cancelling.factsOf(order)).isEqualTo(kept);
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(cancelling.free()).isEqualTo(free);
    assertThat(late.confirmedEmailsOf(order)).isOne();
  }

  /** R1: the capture of a payment that went back delivered once more: the same refund, and Razorpay asked once. */
  @Test
  void aRefundedPaymentDeliveredAgainChangesNothing() {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    cancelling.leaveFree(0);
    Report report = late.pays(open);
    UUID attempt = late.attemptOf(order, 1);
    Settled once = late.settledOf(attempt);
    Facts refunded = cancelling.factsOf(order);

    listener.on(late.capturedOf(order, attempt));
    latePayments.settle(late.capturedOf(order, attempt));

    assertThat(late.settledOf(attempt)).isEqualTo(once);
    assertThat(once.refunds()).hasSize(1);
    assertThat(cancelling.factsOf(order)).isEqualTo(refunded);
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
  }

  /** R2: the capture of a cancelled order with stock left, delivered ten times at once besides its own delivery. */
  @Test
  void aCaptureDeliveredTenTimesAtOnceBringsTheOrderBackOnce(CapturedOutput output) throws Exception {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    int free = cancelling.free();

    UUID attempt = tenAtOnce(open);

    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CONFIRMED",
                "CAPTURED",
                "COMMITTED",
                List.of(
                    "- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SYSTEM", "CANCELLED CONFIRMED SYSTEM"),
                List.of(),
                0));
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled("CAME_BACK", List.of(), 0));
    assertThat(late.reservationsOf(attempt)).isOne();
    assertThat(cancelling.free()).as("one unit, once").isEqualTo(free - 1);
    assertThat(late.confirmedEmailsOf(order)).isOne();
    assertThat(Logs.withEvent(output, "late_payment_kept"))
        .filteredOn(line -> line.path("orderId").asString("").equals(order.id().value().toString()))
        .hasSize(1);
  }

  /** R2: the same with nothing left in stock: one refund, asked of Razorpay once, and one email. */
  @Test
  void aCaptureDeliveredTenTimesAtOnceGoesBackOnce() throws Exception {
    Open open = late.open(shopper);
    Placed order = open.order();
    late.ranOut(order);
    cancelling.leaveFree(0);

    UUID attempt = tenAtOnce(open);

    long total = late.totalOf(order);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("OUT_OF_STOCK", List.of(total + " PROCESSED PAID_LATE"), 1));
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CANCELLED");
    assertThat(cancelling.free()).isZero();
    assertThat(RazorpayStandIn.refunds(paymentOf(attempt))).hasSize(1);
  }

  /**
   * R3: a late payment and another shopper's order for the last unit at the same moment, ten rounds: exactly one of
   * them gets it, and the stock never goes below zero.
   */
  @Test
  void aLatePaymentAndAnotherOrderForTheLastUnitNeverBothGetIt() throws Exception {
    int kept = 0;
    for (int round = 0; round < ROUNDS; round++) {
      // The round before left none free.
      cancelling.leaveFree(5);
      Open open = late.open(late.shopper());
      Placed order = open.order();
      late.ranOut(order);
      cancelling.leaveFree(1);
      Report report = Paying.paid(open.razorpayOrder());
      OrderId other = new OrderId(UUID.randomUUID());
      int at = round;

      List<Object> got =
          race(
              List.<Callable<Object>>of(
                  () -> payments.verify(new VerifyPayment(order.id(), report.payment(), report.signature())),
                  () -> {
                    // Later in each round, so that the rounds meet the late payment at each of its steps.
                    Thread.sleep(4L * at);
                    return inventory.reserve(
                        new ReserveStock(
                              UUID.randomUUID(),
                              other,
                            List.of(new ReserveStock.Line(new SkuId(UUID.fromString(cancelling.sku())), 1)),
                            30));
                  }));
      late.paying.awaitListeners();

      UUID attempt = late.attemptOf(order, 1);
      Settled settled = late.settledOf(attempt);
      boolean otherGotIt = ((Reservation) got.get(1)).outcome() == ReservationOutcome.RESERVED;
      assertThat(settled.decision()).as("round %d", round).isIn("CAME_BACK", "OUT_OF_STOCK");
      boolean cameBack = settled.decision().equals("CAME_BACK");
      assertThat(cameBack).as("round %d: exactly one gets the last unit", round).isNotEqualTo(otherGotIt);
      assertThat(cancelling.free()).as("round %d", round).isZero();
      assertThat(stockNeverBelowZero()).isTrue();
      if (cameBack) {
        kept++;
        assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
        assertThat(settled.refunds()).isEmpty();
      } else {
        assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
        assertThat(settled.refunds()).hasSize(1);
        assertThat(late.unitsOf(attempt)).isNull();
      }
    }
    System.out.printf("late_payment_races: the late payment got the last unit in %d of %d rounds%n", kept, ROUNDS);
  }

  /** R4: two late payments of one cancelled order at once: one brings it back, and the other goes back. */
  @Test
  void twoLatePaymentsOfOneOrderAtOnceKeepOne() throws Exception {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    late.ranOut(order);
    int free = cancelling.free();
    Report one = Paying.paid(first);
    Report two = Paying.paid(second);

    race(
        List.<Callable<Object>>of(
            () -> payments.verify(new VerifyPayment(order.id(), one.payment(), one.signature())),
            () -> payments.verify(new VerifyPayment(order.id(), two.payment(), two.signature()))));
    late.paying.awaitListeners();
    // A delivery that met the other's stock is tried again, as the job event_retry does.
    retryFailedCapturesOf(order);

    UUID a = late.attemptOf(order, 1);
    UUID b = late.attemptOf(order, 2);
    Set<String> decisions = new HashSet<>(List.of(decisionOf(a), decisionOf(b)));
    assertThat(decisions).containsExactlyInAnyOrder("CAME_BACK", "PAID_ALREADY");
    UUID refunded = decisionOf(a).equals("PAID_ALREADY") ? a : b;
    long total = late.totalOf(order);
    assertThat(late.settledOf(refunded).refunds()).containsExactly(total + " PROCESSED PAID_TWICE");
    assertThat(late.unitsOf(refunded)).as("the payment that goes back holds nothing").isNull();
    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(cancelling.free()).as("one unit, once").isEqualTo(free - 1);
    assertThat(late.confirmedEmailsOf(order)).isOne();
  }

  /**
   * R5: a second payment of a paid order comes while the shopper's cancel of it is being written. The decision waits
   * for the cancel under the order's lock, so it sees the cancel: the payment came after it, and goes back once.
   */
  @Test
  void aDecisionWaitsForACancelThatIsBeingWritten() throws Exception {
    Placed order = cancelling.waiting(shopper);
    String first = cancelling.paying.begin(shopper.person(), order);
    String second = cancelling.paying.begin(shopper.person(), order);
    Report one = Paying.paid(first);
    Report two = Paying.paid(second);
    Paying.assertPaid(Paying.check(shopper.person(), order, one));
    assertThat(late.statusOf(order)).isEqualTo("CONFIRMED");
    UUID attempt = late.attemptOf(order, 2);
    // Its row as an earlier delivery left it, written and claimed by nobody. A first write would wait for the cancel
    // already, in the check of the row's order, before any decision.
    shop.getBean(LatePaymentBook.class).open(attempt, order.id());
    CountDownLatch written = new CountDownLatch(1);
    CountDownLatch commit = new CountDownLatch(1);
    TransactionTemplate transaction = new TransactionTemplate(shop.getBean(PlatformTransactionManager.class));
    Future<?> cancel =
        threads.submit(
            () ->
                transaction.executeWithoutResult(
                    open -> {
                      shop.getBean(OrderStates.class)
                          .move(
                              new Move(
                                  order.id(),
                                  OrderStatus.CONFIRMED,
                                  OrderStatus.CANCELLED,
                                  Mover.shopper(order.shopper()),
                                  null,
                                  UUID.randomUUID()));
                      written.countDown();
                      try {
                        commit.await(30, TimeUnit.SECONDS);
                      } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                      }
                    }));
    assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();

    // Payment hears the second payment, and its own listener waits for the order's row. One more delivery beside it.
    payments.verify(new VerifyPayment(order.id(), two.payment(), two.signature()));
    PaymentCaptured captured = late.capturedOf(order, attempt);
    Future<?> delivery = threads.submit(() -> latePayments.settle(captured));
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> waitsForTheOrdersLock() || decidedYet(attempt));
    commit.countDown();
    cancel.get(30, TimeUnit.SECONDS);
    delivery.get(30, TimeUnit.SECONDS);
    late.paying.awaitListeners();

    assertThat(late.settledOf(attempt).decision()).isEqualTo("CANCELLED_FIRST");
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(RazorpayStandIn.refunds(two.payment())).as("the second, once").hasSize(1);
    assertThat(RazorpayStandIn.refunds(one.payment())).as("the first, by the cancel").hasSize(1);
  }

  /**
   * S2: the shopper cancelled, then the late payment went back first, and the cancel's own refund listener runs
   * after it, as a late delivery: the money goes back once.
   */
  @Test
  void aCancelsRefundAfterTheLatePaymentsGivesNothingMore(CapturedOutput output) {
    Open open = late.open(shopper);
    Placed order = open.order();
    Report report = Paying.paid(open.razorpayOrder());
    assertCancelled(cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()), order);
    cancelling.factsOf(order);
    late.hears(order, report);
    UUID attempt = late.attemptOf(order, 1);
    Settled refunded = late.settledOf(attempt);

    cancelListeners().refund(cancelOf(order));

    assertThat(late.settledOf(attempt)).isEqualTo(refunded);
    assertThat(refunded.refunds()).hasSize(1);
    assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
    assertThat(Logs.withEvent(output, "cancelled_order_refund_not_asked"))
        .anySatisfy(line -> assertThat(line.path("outcome").asString()).isEqualTo("TOO_MUCH"));
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /**
   * The shopper pays, payment hears it and publishes its capture, and ten more deliveries of the capture start at
   * once beside the shop's own. One more comes after all of them, as the retry of one that waited.
   */
  private UUID tenAtOnce(Open open) throws Exception {
    Placed order = open.order();
    UUID attempt = late.attemptOf(order, 1);
    // Made before the capture is heard, so that the ten start the moment after it, beside the shop's own delivery.
    PaymentCaptured captured =
        new PaymentCaptured(order.id(), attempt, new Money(late.totalOf(order)), Instant.now());
    Report report = Paying.paid(open.razorpayOrder());
    payments.verify(new VerifyPayment(order.id(), report.payment(), report.signature()));
    List<Callable<Boolean>> deliveries = new ArrayList<>();
    for (int each = 0; each < AT_ONCE; each++) {
      deliveries.add(
          () -> {
            try {
              listener.on(captured);
              return true;
            } catch (IllegalStateException | ServiceException waits) {
              return false;
            }
          });
    }
    race(deliveries);
    late.paying.awaitListeners();
    retryFailedCapturesOf(order);
    listener.on(captured);
    return attempt;
  }

  /** Hands every failed delivery of a capture of the order to its listener again, and waits for it. */
  private void retryFailedCapturesOf(Placed order) {
    String like = "%" + order.id().value() + "%";
    // Every failed event is read, because the tests leave more than the library's 100 in the database they share.
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(
                publication ->
                    publication.getEvent() instanceof PaymentCaptured captured
                        && captured.order().equals(order.id())));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    "SELECT count(*) = 0 FROM platform.event_publication WHERE listener_id = 'order.confirm_paid_order'"
                        + " AND serialized_event LIKE ? AND status <> 'COMPLETED'",
                    Boolean.class,
                    like));
  }

  private String decisionOf(UUID attempt) {
    return String.valueOf(late.settledOf(attempt).decision());
  }

  /** Read straight from the table, without waiting for listeners, one of which waits for the order's row here. */
  private boolean decidedYet(UUID attempt) {
    return database.queryForObject(
        "SELECT count(*) > 0 FROM orders.late_payments WHERE payment_id = ? AND decision IS NOT NULL",
        Boolean.class,
        attempt);
  }

  /** Whether a decision waits for the order's row, which another transaction holds. */
  private boolean waitsForTheOrdersLock() {
    return database.queryForObject(
        "SELECT count(*) > 0 FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE '%FOR UPDATE OF o%'",
        Boolean.class);
  }

  private String paymentOf(UUID attempt) {
    return database.queryForObject(
        "SELECT razorpay_payment_id FROM payment.payments WHERE id = ?", String.class, attempt);
  }

  private boolean stockNeverBelowZero() {
    return database.queryForObject(
        "SELECT on_hand >= reserved AND reserved >= 0 FROM inventory.stock WHERE sku_id = ?::uuid",
        Boolean.class,
        cancelling.sku());
  }

  private CancelledOrders cancelListeners() {
    return new CancelledOrders(
        shop.getBean(OrderBook.class),
        shop.getBean(LatePaymentBook.class),
        inventory,
        payments,
        shop.getBean(ShoppersApi.class),
        shop.getBean(NotificationApi.class));
  }

  /** The event of the shopper's cancel of a waiting order. */
  private OrderCancelled cancelOf(Placed order) {
    UUID move = cancelling.cancelOf(order);
    Instant at =
        database
            .queryForObject("SELECT at FROM orders.order_status_history WHERE id = ?", Timestamp.class, move)
            .toInstant();
    return new OrderCancelled(order.id(), order.number(), order.shopper(), at, "PENDING_PAYMENT", move, "SHOPPER");
  }

  /** Each call starts behind one gate, and every answer comes back in the order of the calls. */
  private <T> List<T> race(List<? extends Callable<? extends T>> calls) throws Exception {
    CyclicBarrier gate = new CyclicBarrier(calls.size());
    List<Future<? extends T>> running = new ArrayList<>();
    for (Callable<? extends T> call : calls) {
      running.add(
          threads.submit(
              () -> {
                gate.await();
                return call.call();
              }));
    }
    List<T> answers = new ArrayList<>();
    for (Future<? extends T> answer : running) {
      answers.add(answer.get(60, TimeUnit.SECONDS));
    }
    return answers;
  }
}
