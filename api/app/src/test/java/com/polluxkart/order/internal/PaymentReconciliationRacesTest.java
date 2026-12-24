package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Hanging.paidWith;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.payment.internal.Reconciling.A_SECOND;
import static com.polluxkart.payment.internal.Reconciling.LEASE;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Hanging.Paid;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.internal.Reconciling;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

/**
 * Payments that hang (#143) with two runs at once, as after a run outlived its {@code atMost} on one server and the
 * next began on another. The ids are those of docs/design/test/issue-143-payment-reconciliation.md.
 */
@IntegrationTest
class PaymentReconciliationRacesTest {

  private static final int ROUNDS = 3;
  private static final int ATTEMPTS = 5;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Reconciling reconciling;
  private Paying paying;
  private Person shopper;

  @BeforeEach
  void aJobThatTookWhatOthersLeft() {
    reconciling = new Reconciling(shop);
    paying = new Expiring(shop, people, port).paying;
    shopper = people.shopper(port);
    reconciling.takeWhatOthersLeft();
  }

  /** R1: two runs started together take each attempt once: one question, one capture and one confirmed order. */
  @Test
  void twoRunsAtOnceTakeEachAttemptOnce() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < ROUNDS; round++) {
        List<Paid> paid = new ArrayList<>();
        for (int each = 0; each < ATTEMPTS; each++) {
          paid.add(paidWith(paying, reconciling, shopper, "captured"));
        }
        reconciling.clock.advance(Duration.between(reconciling.clock.instant(), paid.getLast().watchedFrom()));
        var start = new CountDownLatch(1);
        List<Future<Integer>> runs = new ArrayList<>();
        for (int run = 0; run < 2; run++) {
          runs.add(
              pool.submit(
                  () -> {
                    start.await();
                    return reconciling.job().run();
                  }));
        }
        start.countDown();
        int ended = 0;
        for (Future<Integer> run : runs) {
          ended += run.get(60, TimeUnit.SECONDS);
        }

        assertThat(ended).as("round " + round).isGreaterThanOrEqualTo(ATTEMPTS);
        for (Paid each : paid) {
          assertThat(reconciling.askedAbout(each.razorpayOrder())).as("round " + round).isOne();
          assertThat(paying.factsOf(each.order())).as("round " + round).isEqualTo(CONFIRMED);
          assertThat(paying.capturesOf(each.order())).as("round " + round).isOne();
          assertThat(paying.attemptOf(each.order(), 1)).as("round " + round).containsEntry("status", "CAPTURED");
        }
      }
    } finally {
      pool.shutdownNow();
    }
  }

  /** R2: an attempt that a run has taken is left alone by every other run until its lease ends. */
  @Test
  void anAttemptThatARunTookIsLeftAloneUntilItsLeaseEnds() {
    Paid paid = paidWith(paying, reconciling, shopper, "captured");
    Instant due = paid.watchedFrom();
    reconciling.addDue(paid.started().plus(A_SECOND));

    // A run on another server takes it, and dies on its way.
    assertThat(reconciling.claim(due)).contains(reconciling.attemptOf(paid.razorpayOrder()));

    reconciling.runAt(due.plus(Duration.ofMinutes(1)));
    reconciling.runAt(due.plus(LEASE).minus(A_SECOND));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isZero();
    assertThat(paying.factsOf(paid.order())).isEqualTo(WAITING);

    reconciling.runAt(due.plus(LEASE));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isOne();
    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
  }

  /** R3: a capture that comes between a look's question and its give-up wins: the give-up changes nothing. */
  @Test
  void aGiveUpAfterACaptureChangesNothing() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report report = Paying.paid(razorpayOrder, Map.of("outcome", "captured"));
    reconciling.addDue(reconciling.startOf(razorpayOrder).plus(A_SECOND));
    UUID attempt = reconciling.attemptOf(razorpayOrder);
    Paying.assertPaid(Paying.check(shopper, order, report));

    assertThat(reconciling.giveUp(attempt, Instant.now())).isFalse();

    assertThat(reconciling.checkOf(razorpayOrder).orElseThrow().givenUpAt()).isNull();
    assertThat(reconciling.givenUp(List.of(attempt))).isEmpty();
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }
}
