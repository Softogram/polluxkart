package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Hanging.AGAIN;
import static com.polluxkart.order.internal.Hanging.linesOf;
import static com.polluxkart.order.internal.Hanging.paidWith;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.payment.internal.Reconciling.A_SECOND;
import static com.polluxkart.payment.internal.Reconciling.LEASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Hanging.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.Reconciling;
import com.polluxkart.payment.internal.Reconciling.Check;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

/**
 * Payments that hang (#143) while Razorpay fails: busy, silent for longer than anybody waits, or a look that breaks
 * off. The ids are those of docs/design/test/issue-143-payment-reconciliation.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentReconciliationFailuresTest {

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

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
    reconciling.mendAll();
  }

  /** F1: a busy Razorpay writes nothing and leaves the attempt stuck, and the next look hears the capture. */
  @Test
  void aBusyRazorpayLeavesTheAttemptStuckAndTheNextLookHearsIt(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant run = paid.watchedFrom();
    RazorpayStandIn.fault("GET", "/v1/orders/" + paid.razorpayOrder() + "/payments", Map.of("status", 500, "times", 3));

    reconciling.runAt(run);

    assertThat(paying.attemptOf(paid.order(), 1)).containsEntry("status", "CREATED");
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(run.plus(AGAIN), run, null));
    assertThat(linesOf(output, "payment_not_checked", paid.order()))
        .singleElement()
        .satisfies(line -> assertThat(line.path("failure").asString()).isEqualTo("BUSY"));
    assertThat(Logs.withEvent(output, "payments_stuck").getLast().path("count").asInt()).isPositive();

    RazorpayStandIn.settle(paid.payment(), "captured");
    reconciling.runAt(run.plus(AGAIN));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(null, null, null));
  }

  /** F2: a watch never ends without an answer, also a year after its end; with an answer it does. */
  @Test
  void aWatchNeverEndsWithoutAnAnswer(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant first = paid.watchedFrom();
    Instant late = paid.end().plus(Duration.ofDays(365));
    reconciling.runAt(first);
    RazorpayStandIn.fault("GET", "/v1/orders/" + paid.razorpayOrder() + "/payments", Map.of("status", 503, "times", 3));

    reconciling.runAt(late);

    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(late.plus(AGAIN), first, null));
    assertThat(linesOf(output, "payment_given_up", paid.order())).isEmpty();

    reconciling.runAt(late.plus(AGAIN));

    assertThat(reconciling.checkOf(paid.razorpayOrder()).orElseThrow().givenUpAt()).isEqualTo(late.plus(AGAIN));
    assertThat(linesOf(output, "payment_given_up", paid.order())).hasSize(1);
  }

  /**
   * F3: a look that breaks off ends the run with its failure. The attempt keeps its lease, so the next runs take the
   * others, and the first run after the lease takes it again.
   */
  @Test
  void aLookThatBreaksOffEndsTheRunAndIsTakenAgainAfterItsLease() {
    Paid other = paidWith(paying, reconciling, shopper, "authorized");
    Instant first = other.watchedFrom();
    reconciling.runAt(first);
    // Begun later, so it has no row yet and comes first.
    Paid broken = paidWith(paying, reconciling, shopper, "authorized");
    reconciling.breakOn(broken.razorpayOrder());
    Instant run = first.plus(AGAIN);

    assertThatThrownBy(() -> reconciling.runAt(run))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("breaks off");

    assertThat(reconciling.checkOf(broken.razorpayOrder())).contains(new Check(run.plus(LEASE), null, null));
    assertThat(reconciling.askedAbout(other.razorpayOrder())).as("left for the next run").isOne();

    reconciling.runAt(run.plus(Duration.ofMinutes(1)));

    assertThat(reconciling.askedAbout(other.razorpayOrder())).isEqualTo(2);
    assertThat(reconciling.askedAbout(broken.razorpayOrder())).isOne();

    reconciling.mendAll();
    reconciling.runAt(run.plus(LEASE).minus(A_SECOND));

    assertThat(reconciling.askedAbout(broken.razorpayOrder())).isOne();

    reconciling.runAt(run.plus(LEASE));

    assertThat(reconciling.askedAbout(broken.razorpayOrder())).isEqualTo(2);
    assertThat(paying.attemptOf(broken.order(), 1)).containsEntry("status", "AUTHORIZED");
  }
}
