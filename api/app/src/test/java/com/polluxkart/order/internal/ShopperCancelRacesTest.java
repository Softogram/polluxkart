package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancel;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Report;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.ServiceException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A shopper's cancel at the same moment as another request (#137). Every race starts behind one gate and runs several
 * rounds with a fresh order, because one burst can pass by luck. The ids are those of
 * docs/design/test/issue-137-shopper-cancels-before-packing.md.
 */
@IntegrationTest
class ShopperCancelRacesTest {

  private static final int AT_ONCE = 10;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Cancelling cancelling;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    cancelling = new Cancelling(shop, people, port);
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    cancelling.tidyUp();
  }

  /** R1: a page that sends one cancel ten times at once, with one key, cancels once and is answered alike. */
  @Test
  void tenRequestsWithOneKeyCancelOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Shopper shopper = cancelling.shopper();
      Paid paid = cancelling.paid(shopper);
      Placed order = paid.order();
      int held = cancelling.held();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> cancel(shopper, order, "CONFIRMED", key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertCancelled(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertOneCancel(paid, held);
    }
  }

  /** R2: ten pages at once, each with its own key: one cancels, and nine are told that the order changed. */
  @Test
  void tenRequestsWithTenKeysCancelOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Shopper shopper = cancelling.shopper();
      Paid paid = cancelling.paid(shopper);
      Placed order = paid.order();
      int held = cancelling.held();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> cancel(shopper, order, "CONFIRMED", UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(answer -> Paying.assertRefused(answer, 409, "order_status_changed"));
      assertOneCancel(paid, held);
    }
  }

  /** R3: the shopper cancels while an admin packs: exactly one of the two happens, and all that follows it. */
  @Test
  void aCancelAndAPackAtOnceMakeExactlyOneMove() throws Exception {
    for (int round = 0; round < 10; round++) {
      Shopper shopper = cancelling.shopper();
      Placed order = cancelling.inCash(shopper);
      int held = cancelling.held();

      List<Object> got =
          race(
              List.of(
                  () -> cancel(shopper, order, "CONFIRMED", UUID.randomUUID()),
                  () -> {
                    try {
                      return cancelling.pack(order);
                    } catch (ServiceException refused) {
                      return refused.errorCode();
                    }
                  }));

      Answer cancel = (Answer) got.get(0);
      Facts facts = cancelling.factsOf(order);
      if (cancel.status() == 200) {
        assertThat(got.get(1)).isEqualTo(OrderErrorCode.ORDER_STATUS_CHANGED);
        assertThat(facts)
            .isEqualTo(
                new Facts(
                    "CANCELLED",
                    "COD_PENDING",
                    "RELEASED",
                    List.of("- CONFIRMED SHOPPER", "CONFIRMED CANCELLED SHOPPER"),
                    List.of(),
                    1));
        assertThat(cancelling.held()).isEqualTo(held - 1);
      } else {
        Paying.assertRefused(cancel, 409, "order_status_changed");
        assertThat(got.get(1)).isInstanceOf(Moved.class);
        assertThat(facts)
            .isEqualTo(
                new Facts(
                    "PACKED",
                    "COD_PENDING",
                    "COMMITTED",
                    List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN"),
                    List.of(),
                    0));
        assertThat(cancelling.held()).isEqualTo(held);
      }
    }
  }

  /**
   * R4: the shopper cancels while the shop confirms the payment of the waiting order: exactly one of the two moves
   * happens, and never a cancelled order that keeps its stock or the money, nor a confirmed one whose stock went back.
   */
  @Test
  void aCancelAndAPaymentAtOnceMakeExactlyOneMove() throws Exception {
    for (int round = 0; round < 10; round++) {
      Shopper shopper = cancelling.shopper();
      Placed order = cancelling.waiting(shopper);
      Report report = Paying.paid(cancelling.paying.begin(shopper.person(), order));

      List<Answer> got =
          race(
              List.of(
                  () -> cancel(shopper, order, "PENDING_PAYMENT", UUID.randomUUID()),
                  () -> Paying.check(shopper.person(), order, report)));

      Answer cancel = got.get(0);
      Facts facts = cancelling.factsOf(order);
      assertThat(facts.moves()).hasSize(2);
      if (cancel.status() == 200) {
        assertThat(facts.status()).isEqualTo("CANCELLED");
        assertThat(facts.stock()).as("a cancelled order keeps no stock").isEqualTo("RELEASED");
        assertThat(facts.moves()).last().isEqualTo("PENDING_PAYMENT CANCELLED SHOPPER");
        // The money that Razorpay took goes back once: by the cancel when it was heard first, or as a late payment
        // when it was heard after the cancel (#144), never both.
        assertThat(facts.refunds()).hasSize(1);
        assertThat(RazorpayStandIn.refunds(report.payment())).hasSize(1);
      } else {
        assertThat(cancel.code()).isIn("payment_being_checked", "order_status_changed");
        assertThat(facts.status()).isEqualTo("CONFIRMED");
        assertThat(facts.payment()).isEqualTo("CAPTURED");
        assertThat(facts.stock()).as("a confirmed order keeps its stock").isEqualTo("COMMITTED");
        assertThat(facts.refunds()).isEmpty();
        assertThat(facts.emails()).isZero();
      }
    }
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One cancel, one release, one refund, one email. */
  private void assertOneCancel(Paid paid, int held) {
    Placed order = paid.order();
    long total =
        database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "REFUNDED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED SHOPPER"),
                List.of(total + " PROCESSED CANCELLED"),
                1));
    assertThat(cancelling.held()).as("the unit went back once").isEqualTo(held - 1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).as("Razorpay was asked once").hasSize(1);
    assertThat(cancelling.published("order.refund_cancelled_order", order)).isOne();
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
