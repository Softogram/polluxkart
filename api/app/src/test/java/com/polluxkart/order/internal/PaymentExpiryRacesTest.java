package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Expiring.A_SECOND;
import static com.polluxkart.order.internal.Expiring.CANCELLED;
import static com.polluxkart.order.internal.Expiring.HOLD;
import static com.polluxkart.order.internal.Paying.WAITING;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.PaymentExpiryChecks;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
 * Payments that run out (#142) with two runs at once, as after a run outlived its {@code atMost} on one server and the
 * next began on another. The ids are those of docs/design/test/issue-142-payment-expiry-job.md.
 */
@IntegrationTest
class PaymentExpiryRacesTest {

  private static final int ROUNDS = 5;
  private static final int ORDERS = 6;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Expiring expiring;
  private Paying paying;
  private Person shopper;

  @BeforeEach
  void aJobThatTookWhatOthersLeft() {
    expiring = new Expiring(shop, people, port);
    paying = expiring.paying;
    shopper = people.shopper(port);
    expiring.takeWhatOthersLeft();
  }

  /** R1: two runs started together take each order once: one question, one move, one release and one email. */
  @Test
  void twoRunsAtOnceCancelEachOrderOnce() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < ROUNDS; round++) {
        List<Placed> orders = new ArrayList<>();
        for (int each = 0; each < ORDERS; each++) {
          Placed order = paying.waiting(shopper);
          paying.begin(shopper, order);
          orders.add(order);
        }
        expiring.clock.advance(
            Duration.between(expiring.clock.instant(), expiring.placedAt(orders.getLast()).plus(HOLD).plus(A_SECOND)));
        var start = new CountDownLatch(1);
        List<Future<Integer>> runs = new ArrayList<>();
        for (int run = 0; run < 2; run++) {
          runs.add(
              pool.submit(
                  () -> {
                    start.await();
                    return expiring.job.run();
                  }));
        }
        start.countDown();
        int cancelled = 0;
        for (Future<Integer> run : runs) {
          cancelled += run.get(60, TimeUnit.SECONDS);
        }

        assertThat(cancelled).as("round " + round).isGreaterThanOrEqualTo(ORDERS);
        for (Placed order : orders) {
          assertThat(paying.factsOf(order)).as("round " + round).isEqualTo(CANCELLED);
          assertThat(expiring.askedAbout(order)).as("round " + round).isOne();
          assertThat(expiring.releasesOf(order)).as("round " + round).isOne();
          assertThat(expiring.ranOutEmailsOf(order)).as("round " + round).isOne();
          assertThat(expiring.ranOutEventsOf(order, "order.release_expired_order")).as("round " + round).isOne();
        }
      }
    } finally {
      pool.shutdownNow();
    }
  }

  /** R2: an order that a run has taken is left alone by every other run until its lease ends. */
  @Test
  void anOrderThatARunTookIsLeftAloneUntilItsLeaseEnds() {
    Placed order = paying.waiting(shopper);
    Instant due = expiring.placedAt(order).plus(HOLD).plus(A_SECOND);
    expiring.checks.addDue(due.minus(HOLD));

    // A run on another server takes it, and dies on its way.
    assertThat(expiring.checks.claim(due.minus(HOLD), due, due.plus(PaymentExpiry.LEASE)))
        .map(PaymentExpiryChecks.Claimed::order)
        .contains(order.id());

    expiring.runAt(due.plus(Duration.ofMinutes(1)));
    expiring.runAt(due.plus(PaymentExpiry.LEASE).minus(A_SECOND));

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(expiring.askedAbout(order)).isZero();

    expiring.runAt(due.plus(PaymentExpiry.LEASE));

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.askedAbout(order)).isOne();
  }
}
