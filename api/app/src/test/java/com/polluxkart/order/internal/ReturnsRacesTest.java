package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Returning.assertAsked;
import static com.polluxkart.order.internal.Returning.assertDeclined;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Returning.Facts;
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

/**
 * Admins who record one return, or decline it, at the same moment (#151): one move, one reason and one email, whatever
 * arrives. Every race starts behind one gate and runs several rounds. The ids are those of
 * docs/design/test/issue-151-returns.md.
 */
@IntegrationTest
class ReturnsRacesTest {

  private static final int AT_ONCE = 10;

  private static final String WHY_NOT = "The seal is broken and the screen has a deep scratch.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Returning returning;
  private Shopper shopper;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    returning = new Returning(shop, people, port);
    shopper = returning.cancelling.shopper();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    returning.tidyUp();
  }

  /** X1: a page that sends one request ten times at once, with one key, records it once and is answered alike. */
  @Test
  void tenRequestsWithOneKeyAskOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = returning.deliveredInCash(shopper);
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> returning.ask(order, "DAMAGED", "Cracked.", key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertAsked(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertAskedOnce(order, "DAMAGED");
    }
  }

  /**
   * X2: ten pages at once, each with its own key and its own reason: one records the return, and nine are told that
   * the order moved. The reason kept is the one of the request that won.
   */
  @Test
  void tenRequestsWithTenKeysAskOnce() throws Exception {
    List<String> reasons = List.of("DAMAGED", "FAULTY", "WRONG_ITEM");
    for (int round = 0; round < 5; round++) {
      Placed order = returning.deliveredInCash(shopper);
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        String reason = reasons.get(i % reasons.size());
        calls.add(() -> returning.ask(order, reason, null, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      List<Integer> won = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        Answer answer = answers.get(i);
        if (answer.status() == 200) {
          won.add(i);
        } else {
          assertThat(answer.status()).as(answer.body()).isEqualTo(409);
          assertThat(answer.code()).isEqualTo("order_status_changed");
        }
      }
      assertThat(won).hasSize(1);
      assertAskedOnce(order, reasons.get(won.getFirst() % reasons.size()));
    }
  }

  /** X3: ten pages decline one return at once, each with its own key: one declines it, and one email says why. */
  @Test
  void tenDeclinesWithTenKeysDeclineOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = returning.deliveredInCash(shopper);
      assertAsked(returning.ask(order, "FAULTY", null, UUID.randomUUID()), order);
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> returning.decline(order, WHY_NOT, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200))
          .singleElement()
          .satisfies(answer -> assertDeclined(answer, order));
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("order_status_changed");
              });
      Facts facts = returning.factsOf(order);
      assertThat(facts.status()).isEqualTo("DELIVERED");
      assertThat(facts.moves()).endsWith("DELIVERED RETURN_REQUESTED ADMIN", "RETURN_REQUESTED DELIVERED ADMIN");
      assertThat(facts.declinedEmails()).isOne();
      assertThat(returning.cancelling.published("order.return_declined_email", order)).isOne();
    }
  }

  /**
   * X4: a decline and a new request of one order at once, after a first request: the decline always wins, because the
   * order waits for its return, and the new request is told that the order moved or, once it is delivered again, asks
   * again with its own email.
   */
  @Test
  void aDeclineAndANewRequestAtOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = returning.deliveredInCash(shopper);
      assertAsked(returning.ask(order, "FAULTY", null, UUID.randomUUID()), order);

      List<Answer> answers =
          race(
              List.of(
                  () -> returning.decline(order, WHY_NOT, UUID.randomUUID()),
                  () -> returning.ask(order, "DAMAGED", null, UUID.randomUUID())));

      assertDeclined(answers.get(0), order);
      Answer again = answers.get(1);
      Facts facts = returning.factsOf(order);
      if (again.status() == 200) {
        assertAsked(again, order);
        assertThat(facts.status()).isEqualTo("RETURN_REQUESTED");
        assertThat(facts.asked()).containsExactly("FAULTY", "DAMAGED");
        assertThat(facts.askedEmails()).isEqualTo(2);
      } else {
        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.code()).isEqualTo("order_status_changed");
        assertThat(facts.status()).isEqualTo("DELIVERED");
        assertThat(facts.asked()).containsExactly("FAULTY");
        assertThat(facts.askedEmails()).isOne();
      }
      assertThat(facts.declinedEmails()).isOne();
    }
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One move, one reason, one email. */
  private void assertAskedOnce(Placed order, String reason) {
    Facts facts = returning.factsOf(order);
    assertThat(facts.status()).isEqualTo("RETURN_REQUESTED");
    assertThat(facts.moves()).endsWith("SHIPPED DELIVERED ADMIN", "DELIVERED RETURN_REQUESTED ADMIN");
    assertThat(facts.asked()).containsExactly(reason);
    assertThat(facts.askedEmails()).isOne();
    assertThat(returning.cancelling.published("order.return_requested_email", order)).isOne();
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
