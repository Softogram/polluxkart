package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Expiring.A_SECOND;
import static com.polluxkart.order.internal.Expiring.CANCELLED;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.Paying.assertPaid;
import static com.polluxkart.order.internal.Paying.check;
import static com.polluxkart.order.internal.Paying.paid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.MoneyOutcome;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * Payments that run out (#142) when something fails: Razorpay, the program between the cancel and the release, a
 * look that breaks off, and a capture that comes just before the cancel. The ids are those of
 * docs/design/test/issue-142-payment-expiry-job.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentExpiryFailuresTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private ExpiredOrders expiredOrders;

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

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  /** F1: Razorpay answers nothing: the order stays as it was, the run says so, and the next run cancels it. */
  @Test
  void anOrderThatRazorpayDoesNotAnswerAboutWaits(CapturedOutput output) {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    failing(razorpayOrder, Map.of("status", 500, "times", 3));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(WAITING);
    assertThat(Logs.withEvent(output, "payment_not_checked"))
        .anySatisfy(
            line -> {
              assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString());
              assertThat(line.path("failure").asString()).isEqualTo("BUSY");
              assertThat(line.path("level").asString()).isEqualTo("WARN");
            });
    assertThat(Logs.withEvent(output, "payment_expiry_unchecked"))
        .anySatisfy(line -> assertThat(line.path("count").asInt()).isPositive());

    expiring.runAMinuteLater();

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.askedAbout(order)).isEqualTo(2);
  }

  /** F2: a connection lost twice is asked again within the look, and the order is cancelled in the same run. */
  @Test
  void aLostConnectionIsAskedAgain() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    failing(razorpayOrder, Map.of("drop", true, "times", 2));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.askedAbout(order)).isOne();
    assertThat(RazorpayStandIn.api("GET", "/v1/orders/" + razorpayOrder + "/payments", null).status())
        .as("both faults were taken")
        .isEqualTo(200);
  }

  /** F3: an order that Razorpay does not answer about keeps no other order waiting. */
  @Test
  void oneOrderThatRazorpayDoesNotAnswerAboutKeepsNoOtherWaiting() {
    Placed older = paying.waiting(shopper);
    failing(paying.begin(shopper, older), Map.of("status", 503, "times", 3));
    Placed younger = paying.waiting(shopper);
    paying.begin(shopper, younger);

    expiring.runAfterTheHold(younger);

    assertThat(paying.factsOf(older)).isEqualTo(WAITING);
    assertThat(paying.factsOf(younger)).isEqualTo(CANCELLED);
  }

  /** F4: money taken by one attempt outweighs another attempt that Razorpay does not answer about. */
  @Test
  void aCaptureOutweighsAnAttemptThatCouldNotBeAsked() {
    Placed order = paying.waiting(shopper);
    failing(paying.begin(shopper, order), Map.of("status", 500, "times", 3));
    paid(paying.begin(shopper, order));

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /**
   * F5: the event of the cancel is saved with the cancel, for both listeners, so a crash before the release loses
   * nothing; and the listeners, run again as after a restart, change nothing.
   */
  @Test
  void aCrashBeforeTheReleaseLosesNothing() {
    Placed order = paying.waiting(shopper);
    paying.begin(shopper, order);

    expiring.runAfterTheHold(order);

    assertThat(expiring.ranOutEventsOf(order, "order.release_expired_order")).isOne();
    assertThat(expiring.ranOutEventsOf(order, "order.payment_ran_out_email")).isOne();
    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);

    var ranOut = new PaymentRanOut(order.id(), expiring.reservationOf(order), true);
    expiredOrders.release(ranOut);
    expiredOrders.release(ranOut);
    expiredOrders.tell(ranOut);

    assertThat(paying.factsOf(order)).isEqualTo(CANCELLED);
    assertThat(expiring.releasesOf(order)).isOne();
    assertThat(expiring.ranOutEmailsOf(order)).isOne();
  }

  /**
   * F6: a look that breaks off ends the run, which fails; the order before it is cancelled, and the broken one is
   * left alone until its lease ends, and then cancelled.
   */
  @Test
  void aLookThatBreaksOffEndsTheRunAndIsTakenAgainAfterItsLease() {
    Placed first = paying.waitingSince(shopper, Instant.now().minusSeconds(1).truncatedTo(ChronoUnit.MILLIS));
    Placed broken = paying.waiting(shopper);
    expiring.payments.around(
        (order, real) -> {
          if (order.equals(broken.id())) {
            throw new IllegalStateException("payment broke off");
          }
          return real.apply(order);
        });

    assertThatThrownBy(() -> expiring.runAfterTheHold(broken)).hasMessage("payment broke off");

    assertThat(paying.factsOf(first)).isEqualTo(CANCELLED);
    assertThat(paying.factsOf(broken)).isEqualTo(WAITING);

    expiring.payments.around((order, real) -> real.apply(order));
    expiring.runAMinuteLater();

    assertThat(paying.factsOf(broken)).as("its lease holds").isEqualTo(WAITING);
    assertThat(expiring.askedAbout(broken)).isOne();

    expiring.runAfter(broken, Expiring.HOLD.plus(A_SECOND).plus(PaymentExpiry.LEASE).plus(A_SECOND));

    assertThat(paying.factsOf(broken)).isEqualTo(CANCELLED);
    assertThat(expiring.releasesOf(broken)).isOne();
  }

  /** F7: a capture confirmed between payment's answer and the cancel wins, and the order stays confirmed. */
  @Test
  void aCaptureJustBeforeTheCancelWins() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    expiring.payments.around(
        (asked, real) -> {
          var answer = real.apply(asked);
          if (asked.equals(order.id())) {
            assertThat(answer.outcome()).isEqualTo(MoneyOutcome.NONE);
            assertPaid(check(shopper, order, paid(razorpayOrder)));
          }
          return answer;
        });

    expiring.runAfterTheHold(order);

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(expiring.ranOutEmailsOf(order)).isZero();
    assertThat(expiring.releasesOf(order)).isZero();
    assertThat(expiring.ranOutEventsOf(order, "order.release_expired_order")).isZero();

    expiring.runAt(expiring.clock.instant().plus(Duration.ofMinutes(1)));

    assertThat(expiring.askedAbout(order)).isOne();
  }

  /** The next requests for the payments of this Razorpay order meet this fault. */
  private static void failing(String razorpayOrder, Map<String, ?> fault) {
    RazorpayStandIn.fault("GET", "/v1/orders/" + razorpayOrder + "/payments", fault);
  }
}
