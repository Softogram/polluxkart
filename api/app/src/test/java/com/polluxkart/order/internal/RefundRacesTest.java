package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.TOTAL;
import static com.polluxkart.payment.internal.RefundJob.LEASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Refunding.Facts;
import com.polluxkart.order.internal.Refunding.Paid;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.payment.internal.RefundJob;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Refunds asked for at the same moment (#145): one key ten times, ten keys, two refunds that end together, and the
 * job beside the request that wrote a refund. Each round makes at most one refund at the stand-in. The ids are those
 * of docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
class RefundRacesTest {

  private static final int ROUNDS = 5;
  private static final int AT_ONCE = 10;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Refunding refunding;
  private Messages messages;

  @BeforeEach
  void shoppersWhoPaid() {
    refunding = new Refunding(shop, people, port);
    messages = new Messages(port, database);
  }

  @AfterEach
  void answersAgain() {
    RazorpayStandIn.answerAgain();
  }

  /** C1 */
  @Test
  void oneKeyTenTimesAtOnceMakesOneRefund() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Paid paid = refunding.cancelled();
      UUID key = UUID.randomUUID();

      List<RefundAnswer> answers = atOnce(() -> refunding.refundAll(paid, key));

      assertThat(answers).extracting(RefundAnswer::outcome).containsOnly(RefundOutcome.ASKED);
      assertThat(answers).extracting(answer -> answer.refund().id()).as("round %d", round).containsOnly(answers.getFirst().refund().id());
      assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).as("round %d", round).hasSize(1);
      assertThat(refunding.factsOf(paid)).isEqualTo(new Facts("CANCELLED", "REFUNDED", List.of(TOTAL + " PROCESSED"), 1));
    }
  }

  /** C2 */
  @Test
  void tenKeysForAllOfItAtOnceMakeOneRefund() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Paid paid = refunding.cancelled();

      List<RefundAnswer> answers = atOnce(() -> refunding.refundAll(paid, UUID.randomUUID()));

      assertThat(answers.stream().filter(answer -> answer.outcome() == RefundOutcome.ASKED)).as("round %d", round).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.outcome() == RefundOutcome.TOO_MUCH)).hasSize(AT_ONCE - 1);
      assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).as("round %d", round).hasSize(1);
      assertThat(refunding.factsOf(paid).refunds()).containsExactly(TOTAL + " PROCESSED");
    }
  }

  /** C3 */
  @Test
  void twoRefundsThatEndAtTheSameMomentRefundTheOrder() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Paid paid = refunding.cancelled();
      RazorpayStandIn.control(
          "PUT", "/_stub/payments/" + paid.razorpayPayment() + "/refunds-begin", Map.of("status", "pending"));
      SavedRefund first = refunding.refund(paid, 1_000_000, UUID.randomUUID()).refund();
      SavedRefund second = refunding.refund(paid, TOTAL - 1_000_000, UUID.randomUUID()).refund();
      for (SavedRefund refund : List.of(first, second)) {
        RazorpayStandIn.control(
            "POST", "/_stub/refunds/" + refund.razorpayRefundId() + "/settle", Map.of("status", "processed"));
      }
      var processed =
          Messages.of(paid.razorpayPayment()).stream().filter(message -> message.event().equals("refund.processed")).toList();
      assertThat(processed).hasSize(2);

      var together = new CyclicBarrier(2);
      try (var threads = Executors.newFixedThreadPool(2)) {
        List<Future<Integer>> posted = new ArrayList<>();
        for (var message : processed) {
          posted.add(
              threads.submit(
                  () -> {
                    together.await();
                    return messages.post(message).status();
                  }));
        }
        for (Future<Integer> status : posted) {
          assertThat(status.get()).isEqualTo(200);
        }
      }

      assertThat(refunding.factsOf(paid))
          .as("round %d", round)
          .isEqualTo(
              new Facts(
                  "CANCELLED", "REFUNDED", List.of("1000000 PROCESSED", (TOTAL - 1_000_000) + " PROCESSED"), 2));
      assertThat(refunding.published("order.note_refund_processed", paid)).isEqualTo(2);
    }
  }

  /** C4: the job leaves a refund alone while the request that wrote it asks Razorpay for it. */
  @Test
  void theJobLeavesARefundToTheRequestThatAsksForIt() throws Exception {
    RefundJob job = new RefundJob(shop);
    job.takeWhatOthersLeft();
    Paid paid = refunding.cancelled();
    // Slow, and still within the time that the shop waits.
    RazorpayStandIn.fault("POST", "/v1/payments/*/refund", Map.of("delay_ms", 1_500, "times", 1));

    try (var threads = Executors.newSingleThreadExecutor()) {
      Future<RefundAnswer> asking = threads.submit(() -> refunding.refundAll(paid, UUID.randomUUID()));
      await()
          .atMost(Duration.ofSeconds(5))
          .until(
              () ->
                  database.queryForObject(
                          "SELECT count(*) FROM payment.refunds WHERE order_id = ?",
                          Integer.class,
                          paid.order().id().value())
                      == 1);
      job.runAt(Instant.now().plus(LEASE).minusSeconds(30));
      assertThat(asking.get().refund().status().name()).isEqualTo("PROCESSED");
    }

    assertThat(job.listsAskedOf(paid.razorpayPayment())).isZero();
    assertThat(job.refundsAskedOf(paid.razorpayPayment())).isZero();
    job.runAt(Instant.now().plus(LEASE).plus(Duration.ofMinutes(1)));
    assertThat(job.listsAskedOf(paid.razorpayPayment())).as("ended, so never taken").isZero();
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  private static <T> List<T> atOnce(Callable<T> call) throws Exception {
    var together = new CyclicBarrier(AT_ONCE);
    var calls = new ArrayList<Callable<T>>();
    for (int i = 0; i < AT_ONCE; i++) {
      calls.add(
          () -> {
            together.await();
            return call.call();
          });
    }
    try (var threads = Executors.newFixedThreadPool(AT_ONCE)) {
      var answers = new ArrayList<T>();
      for (Future<T> answer : threads.invokeAll(calls)) {
        answers.add(answer.get());
      }
      return answers;
    }
  }
}
