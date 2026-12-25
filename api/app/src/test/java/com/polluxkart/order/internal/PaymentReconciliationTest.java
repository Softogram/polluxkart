package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Expiring.CANCELLED;
import static com.polluxkart.order.internal.Hanging.AGAIN;
import static com.polluxkart.order.internal.Hanging.linesOf;
import static com.polluxkart.order.internal.Hanging.paidWith;
import static com.polluxkart.order.internal.Hanging.runLines;
import static com.polluxkart.order.internal.Paying.CONFIRMED;
import static com.polluxkart.order.internal.Paying.WAITING;
import static com.polluxkart.order.internal.PaymentCreationTest.pay;
import static com.polluxkart.payment.internal.Reconciling.A_SECOND;
import static com.polluxkart.payment.internal.Reconciling.WATCH_FROM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Hanging.Paid;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.internal.Reconciling;
import com.polluxkart.payment.internal.Reconciling.Check;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.JsonNode;

/**
 * Payments that hang (#143): which attempts payment's job watches, what it finds of their money at the stand-in of
 * Razorpay, when it gives one up, and what follows for the order through order's own listener and job. The stand-in
 * sends no message by itself in these tests, so every payment here is one whose messages were lost. The ids are those
 * of docs/design/test/issue-143-payment-reconciliation.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentReconciliationTest {

  private static final Check ENDED = new Check(null, null, null);

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private PaymentApi payments;

  private Reconciling reconciling;
  private Expiring expiring;
  private Paying paying;
  private Person shopper;

  @BeforeEach
  void jobsThatTookWhatOthersLeft() {
    reconciling = new Reconciling(shop);
    expiring = new Expiring(shop, people, port);
    paying = expiring.paying;
    shopper = people.shopper(port);
    reconciling.takeWhatOthersLeft();
    expiring.takeWhatOthersLeft();
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
    reconciling.mendAll();
  }

  // Which attempts, and stuck ones

  /** W1: an attempt is watched from an hour after it began, strictly; one that Razorpay never created, never. */
  @Test
  void anAttemptIsWatchedFromAnHourAfterItBegan() {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Placed notCreated = paying.waiting(shopper);
    RazorpayStandIn.fault("POST", "/v1/orders", Map.of("status", 500, "times", 1));
    assertThat(pay(shopper.browser(), notCreated.number(), UUID.randomUUID().toString()).status()).isEqualTo(503);

    reconciling.runAt(paid.started().plus(WATCH_FROM));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isZero();
    assertThat(reconciling.checkOf(paid.razorpayOrder())).isEmpty();

    reconciling.runAt(paid.watchedFrom());

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isOne();
    assertThat(reconciling.checkOf(paid.razorpayOrder())).isPresent();

    reconciling.runAt(paid.started().plus(Duration.ofHours(2)));

    assertThat(paying.attemptOf(notCreated, 1)).containsEntry("status", "NOT_CREATED");
    assertThat(reconciling.checksOfOrder(notCreated.id().value())).isZero();
  }

  /**
   * W2, W3: money that Razorpay holds and has not taken is stuck from the first look on, its order waits, and it is
   * counted for the alarm at every run, also one that does not look at it, with nobody named.
   */
  @Test
  void moneyAuthorizedAndNotTakenIsStuckAndCountedAtEveryRun(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant run = paid.watchedFrom();

    reconciling.runAt(run);

    assertThat(paying.attemptOf(paid.order(), 1)).containsEntry("status", "AUTHORIZED");
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(run.plus(AGAIN), run, null));
    expiring.runAt(run);
    assertThat(expiring.askedAbout(paid.order())).isOne();
    assertThat(paying.factsOf(paid.order())).as("money on its way keeps the order waiting").isEqualTo(WAITING);
    JsonNode counted = Logs.withEvent(output, "payments_stuck").getLast();
    assertThat(counted.path("level").asString()).isEqualTo("WARN");
    assertThat(counted.path("count").asInt()).isPositive().isEqualTo(reconciling.stuckCount());
    int before = Logs.withEvent(output, "payments_stuck").size();

    reconciling.runAt(run.plus(Duration.ofMinutes(5)));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isOne();
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(run.plus(AGAIN), run, null));
    List<JsonNode> stuck = Logs.withEvent(output, "payments_stuck");
    assertThat(stuck).hasSize(before + 1);
    assertThat(stuck.getLast().path("count").asInt()).isPositive().isEqualTo(reconciling.stuckCount());
    Logs.assertNeverMention(
        runLines(output),
        shopper.id().toString(),
        paid.order().number(),
        paid.razorpayOrder(),
        "Priya Sharma",
        "9876543210",
        "Lotus Apartments");
  }

  /** W4: a capture that nobody reported is found at the next look, the order confirmed once, and never asked again. */
  @Test
  void aCaptureThatNobodyReportedIsFoundAndTheOrderConfirmedOnce() {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant run = paid.watchedFrom();
    reconciling.runAt(run);
    RazorpayStandIn.settle(paid.payment(), "captured");

    reconciling.runAt(run.plus(AGAIN));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(paid.order())).isOne();
    assertThat(paying.attemptOf(paid.order(), 1)).containsEntry("status", "CAPTURED");
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(ENDED);

    reconciling.runAt(run.plus(Duration.ofDays(5)));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isEqualTo(2);
    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(paid.order())).isOne();
  }

  /** W5: money that Razorpay gave back is a mismatch, the watch goes quiet, and order's job cancels the order once. */
  @Test
  void moneyThatRazorpayGaveBackIsAMismatchAndTheOrderIsCancelledOnce(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant run = paid.watchedFrom();
    reconciling.runAt(run);
    RazorpayStandIn.settle(paid.payment(), "refunded");

    reconciling.runAt(run.plus(AGAIN));

    assertThat(paying.attemptOf(paid.order(), 1))
        .containsEntry("status", "MISMATCHED")
        .containsEntry("mismatch", "REFUNDED");
    Check quiet = reconciling.checkOf(paid.razorpayOrder()).orElseThrow();
    assertThat(quiet.stuckSince()).isNull();
    assertThat(quiet.next()).isAfter(run.plus(AGAIN));

    expiring.runAt(run.plus(AGAIN).plus(A_SECOND));
    expiring.runAt(run.plus(Duration.ofHours(1)));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CANCELLED);
    assertThat(expiring.releasesOf(paid.order())).isOne();
    assertThat(expiring.ranOutEmailsOf(paid.order())).isOne();
    assertThat(linesOf(output, "payment_mismatch", paid.order())).hasSize(1);
  }

  /** W6: a payment at work is stuck, and quiet again once Razorpay says that it failed. */
  @Test
  void aPaymentAtWorkIsStuckUntilItFails() {
    Paid paid = paidWith(paying, reconciling, shopper, "pending");
    Instant run = paid.watchedFrom();

    reconciling.runAt(run);

    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(run.plus(AGAIN), run, null));

    RazorpayStandIn.settle(paid.payment(), "failed");
    reconciling.runAt(run.plus(AGAIN));

    Check quiet = reconciling.checkOf(paid.razorpayOrder()).orElseThrow();
    assertThat(quiet.stuckSince()).isNull();
    assertThat(quiet.next()).isAfter(run.plus(AGAIN));
    assertThat(paying.attemptOf(paid.order(), 1)).containsEntry("status", "CREATED");
  }

  /** W7: an attempt that the page's report captured meanwhile is done, without asking Razorpay again. */
  @Test
  void anAttemptCapturedMeanwhileIsDoneWithoutAsking() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Report report = Paying.paid(razorpayOrder, Map.of("outcome", "authorized"));
    Instant run = reconciling.startOf(razorpayOrder).plus(WATCH_FROM).plus(A_SECOND);
    reconciling.runAt(run);
    int stuck = reconciling.stuckCount();
    RazorpayStandIn.settle(report.payment(), "captured");
    Paying.assertPaid(Paying.check(shopper, order, report));

    assertThat(reconciling.stuckCount()).as("captured, so no longer stuck").isEqualTo(stuck - 1);

    reconciling.runAt(run.plus(AGAIN));

    assertThat(reconciling.askedAbout(razorpayOrder)).isOne();
    assertThat(reconciling.checkOf(razorpayOrder)).contains(ENDED);
    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
  }

  /**
   * W8: an attempt that a payment of another amount made {@code MISMATCHED} is still watched. That money does not
   * count as stuck, and the right payment, captured later with its messages lost, confirms the order.
   */
  @Test
  void anAttemptPaidWithAnotherAmountIsWatchedUntilTheRightPaymentComes() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    Paying.check(shopper, order, Paying.paid(razorpayOrder, Map.of("outcome", "authorized", "amount", 100)));
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "MISMATCHED");
    Instant run = reconciling.startOf(razorpayOrder).plus(WATCH_FROM).plus(A_SECOND);

    reconciling.runAt(run);

    Check quiet = reconciling.checkOf(razorpayOrder).orElseThrow();
    assertThat(quiet.stuckSince()).as("money of another amount does not pay the order").isNull();

    RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "captured"));
    reconciling.runAt(quiet.next());

    assertThat(paying.factsOf(order)).isEqualTo(CONFIRMED);
    assertThat(paying.attemptOf(order, 1)).containsEntry("status", "CAPTURED");
    assertThat(reconciling.checkOf(razorpayOrder)).contains(ENDED);
  }

  // The end of a watch

  /**
   * G1, G2: money still authorized at the end of the watch is stuck, at the next look after it given up once, and
   * order's job then cancels the order once. The unit test U2 has the second after the end.
   */
  @Test
  void moneyStillAuthorizedAfterTheWatchIsGivenUpAndTheOrderCancelledOnce(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant first = paid.watchedFrom();
    Instant end = paid.end();
    reconciling.runAt(first);

    reconciling.runAt(end);

    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(end.plus(AGAIN), first, null));
    assertThat(linesOf(output, "payment_given_up", paid.order())).isEmpty();

    reconciling.runAt(end.plus(AGAIN));

    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(new Check(null, null, end.plus(AGAIN)));
    assertThat(linesOf(output, "payment_given_up", paid.order()))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("ERROR");
              assertThat(line.path("attempt").asInt()).isOne();
              assertThat(line.path("razorpayOrderId").asString()).isEqualTo(paid.razorpayOrder());
            });
    assertThat(paying.factsOf(paid.order())).as("payment never moves an order").isEqualTo(WAITING);
    assertThat(payments.moneyOf(paid.order().id()).outcome()).isEqualTo(MoneyOutcome.NONE);

    expiring.runAt(end.plus(AGAIN).plus(A_SECOND));
    expiring.runAt(end.plus(Duration.ofHours(1)));
    reconciling.runAt(end.plus(Duration.ofDays(1)));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CANCELLED);
    assertThat(expiring.releasesOf(paid.order())).isOne();
    assertThat(expiring.ranOutEmailsOf(paid.order())).isOne();
    assertThat(linesOf(output, "payment_given_up", paid.order())).hasSize(1);
    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isEqualTo(3);
  }

  /** G3: a capture a minute before the end is taken: the order confirmed, never given up, never cancelled. */
  @Test
  void aCaptureAMinuteBeforeTheEndIsTaken(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant end = paid.end();
    reconciling.runAt(paid.watchedFrom());
    RazorpayStandIn.settle(paid.payment(), "captured");

    reconciling.runAt(end.minus(Duration.ofMinutes(1)));
    reconciling.runAt(end.plus(A_SECOND));
    paying.awaitListeners();
    expiring.runAt(end.plus(Duration.ofSeconds(2)));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(ENDED);
    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isEqualTo(2);
    assertThat(expiring.askedAbout(paid.order())).isZero();
    assertThat(linesOf(output, "payment_given_up", paid.order())).isEmpty();
  }

  /** G4: money captured after all, after its watch was given up, still confirms the order: a capture always wins. */
  @Test
  void aCaptureAfterTheWatchWasGivenUpStillWins() {
    Paid paid = paidWith(paying, reconciling, shopper, "authorized");
    Instant end = paid.end();
    reconciling.runAt(paid.watchedFrom());
    reconciling.runAt(end.plus(A_SECOND));
    assertThat(reconciling.checkOf(paid.razorpayOrder()).orElseThrow().givenUpAt()).isEqualTo(end.plus(A_SECOND));
    RazorpayStandIn.settle(paid.payment(), "captured");

    expiring.runAt(end.plus(Duration.ofSeconds(2)));

    assertThat(paying.factsOf(paid.order())).isEqualTo(CONFIRMED);
    assertThat(paying.capturesOf(paid.order())).isOne();
    assertThat(payments.moneyOf(paid.order().id()).outcome()).isEqualTo(MoneyOutcome.TAKEN);
    assertThat(reconciling.givenUp(List.of(reconciling.attemptOf(paid.razorpayOrder())))).hasSize(1);
  }

  /**
   * G5: an order cancelled after its hold with its payment failed; the bank says yes on day 2 and Razorpay captures,
   * its messages lost. A quiet look finds the money, and the order comes back with its stock held again (#144).
   */
  @Test
  void aLateCaptureOfACancelledOrderIsFoundAndBringsItBack(CapturedOutput output) {
    Paid paid = paidWith(paying, reconciling, shopper, "failed");
    expiring.runAfterTheHold(paid.order());
    assertThat(paying.factsOf(paid.order())).isEqualTo(CANCELLED);
    reconciling.runAt(paid.watchedFrom());
    assertThat(reconciling.checkOf(paid.razorpayOrder()).orElseThrow().stuckSince()).as("quiet").isNull();
    RazorpayStandIn.settle(paid.payment(), "captured");

    reconciling.runAt(paid.started().plus(Duration.ofDays(2)));

    assertThat(paying.attemptOf(paid.order(), 1)).containsEntry("status", "CAPTURED");
    assertThat(reconciling.checkOf(paid.razorpayOrder())).contains(ENDED);
    Paying.Facts back = paying.factsOf(paid.order());
    assertThat(back.status()).isEqualTo("CONFIRMED");
    assertThat(back.payment()).isEqualTo("CAPTURED");
    assertThat(back.stock()).isEqualTo("COMMITTED");
    assertThat(back.moves()).endsWith("PENDING_PAYMENT CANCELLED SYSTEM", "CANCELLED CONFIRMED SYSTEM");
    assertThat(linesOf(output, "captured_payment_without_order", paid.order())).hasSize(1);
  }

  /** G7: the 4 days of a watch count from the attempt's newest payment, not from its first. */
  @Test
  void theWatchCountsFromTheNewestPayment() {
    Placed order = paying.waiting(shopper);
    String razorpayOrder = paying.begin(shopper, order);
    String declined =
        RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "failed")).required("payment").required("id").asString();
    Instant firstCreated = Reconciling.createdAtOf(declined);
    // Razorpay writes whole seconds: the second payment comes two of them later, after the attempt's start too.
    await()
        .atMost(Duration.ofSeconds(5))
        .until(() -> Instant.now().getEpochSecond() > firstCreated.getEpochSecond() + 1);
    RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "authorized"));
    Instant started = reconciling.startOf(razorpayOrder);
    Instant endOfTheFirst = (firstCreated.isAfter(started) ? firstCreated : started).plus(Hanging.WATCH);
    reconciling.runAt(started.plus(WATCH_FROM).plus(A_SECOND));

    reconciling.runAt(endOfTheFirst.plus(A_SECOND));

    Check check = reconciling.checkOf(razorpayOrder).orElseThrow();
    assertThat(check.givenUpAt()).isNull();
    assertThat(check.stuckSince()).isNotNull();
  }

  /**
   * G6: a quiet attempt is asked at growing times, never more than 25 times in all, and once its watch is over, never
   * again.
   */
  @Test
  void aQuietAttemptIsAskedLessOftenAndThenNeverAgain() {
    Paid paid = paidWith(paying, reconciling, shopper, "failed");
    Instant run = paid.watchedFrom();
    List<Duration> waits = new ArrayList<>();
    while (true) {
      reconciling.runAt(run);
      Check check = reconciling.checkOf(paid.razorpayOrder()).orElseThrow();
      if (check.ended()) {
        break;
      }
      assertThat(check.stuckSince()).isNull();
      waits.add(Duration.between(run, check.next()));
      run = check.next();
      assertThat(waits).as("looks").hasSizeLessThan(25);
    }

    assertThat(run).isAfter(paid.end());
    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isEqualTo(waits.size() + 1).isBetween(20, 25);
    // Less and less often, but for the last look, which comes just after the end.
    assertThat(waits.subList(0, waits.size() - 1)).isSortedAccordingTo(Comparator.naturalOrder());
    assertThat(waits).allSatisfy(wait -> assertThat(wait).isBetween(A_SECOND, Duration.ofHours(12)));
    assertThat(waits.getFirst()).isGreaterThanOrEqualTo(Duration.ofMinutes(15));

    reconciling.runAt(paid.end().plus(Duration.ofDays(1)));

    assertThat(reconciling.askedAbout(paid.razorpayOrder())).isEqualTo(waits.size() + 1);
  }

  // Order's job

  /** O1: order's job looks at an order that waits every 30 seconds for an hour after placing, then every 15 minutes. */
  @Test
  void orderLooksLessOftenAtAnOrderThatWaitedLongerThanAnHour() {
    // In the past, so that the history, which the shop's own clock writes, keeps its order.
    Instant placed = Instant.now().minusSeconds(5).truncatedTo(ChronoUnit.MILLIS);
    Placed older = paying.waitingSince(shopper, placed);
    Placed newer = paying.waitingSince(shopper, placed.plus(A_SECOND));
    for (Placed order : List.of(older, newer)) {
      RazorpayStandIn.pay(paying.begin(shopper, order), Map.of("outcome", "authorized"));
    }
    Instant run = placed.plus(Duration.ofHours(1)).plus(A_SECOND);

    expiring.runAt(run);

    assertThat(expiring.nextCheckOf(older)).isEqualTo(run.plus(Duration.ofMinutes(15)));
    assertThat(expiring.nextCheckOf(newer)).as("exactly an hour").isEqualTo(run.plus(Duration.ofSeconds(30)));
    assertThat(paying.factsOf(older)).isEqualTo(WAITING);
    assertThat(paying.factsOf(newer)).isEqualTo(WAITING);
  }
}
