package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Replacing.assertReplaced;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Replacing.Facts;
import com.polluxkart.payment.RazorpayStandIn;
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
 * Presses that meet (#403): one replacement for each return, one unit of stock held for it, one return of the units
 * that came back, one email, and never a refund or a credit note beside it, whatever arrives at the same moment. Every
 * race starts behind one gate and runs several rounds. The ids are those of docs/design/test/issue-403-replacement.md.
 */
@IntegrationTest
class ReplacementRacesTest {

  private static final int AT_ONCE = 10;

  private static final String WHY_NOT = "The seal is broken and the screen has a deep scratch.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Replacing replacing;
  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    replacing = new Replacing(shop, people, port);
    accepting = replacing.accepting;
    cancelling = replacing.cancelling;
    shopper = cancelling.shopper();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    replacing.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * R1: a page that sends one press ten times at once, with one key, replaces once and holds one replacement, and
   * every answer is the first.
   */
  @Test
  void tenRequestsWithOneKeyReplaceOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedAndPaid(shopper).order();
      int held = cancelling.held();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> replacing.replace(order, List.of(1), null, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertReplaced(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertReplacedOnce(order);
      assertThat(cancelling.held()).as("one unit held, once").isEqualTo(held + 1);
      assertThat(replacing.reservationsOf(order)).containsExactly("RETURNED", "COMMITTED");
    }
  }

  /**
   * R2: ten pages at once, each with its own key: one replaces, and nine are told that the order moved or that a
   * replacement is being accepted. Each of the nine gives back what it held.
   */
  @Test
  void tenRequestsWithTenKeysReplaceOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedInCashCollected(shopper);
      int held = cancelling.held();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        // Every second page wrote off the unit: the one that wins is the one whose check is kept.
        boolean writesOff = i % 2 == 1;
        calls.add(
            () ->
                replacing.replace(
                    order, List.of(writesOff ? 0 : 1), writesOff ? "Its screen is cracked." : null, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("order_status_changed", "replacement_in_progress");
              });
      Facts facts = assertReplacedOnce(order);
      assertThat(facts.unitsBack()).hasSize(facts.checked().equals(List.of("1 1")) ? 1 : 0);
      assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
      assertThat(cancelling.held()).as("the losers gave back what they held").isEqualTo(held + 1);
      assertThat(replacing.reservationsOf(order))
          .filteredOn(status -> !status.equals("RELEASED"))
          .containsExactly("RETURNED", "COMMITTED");
    }
  }

  /**
   * R3: "Send a replacement", "Accept the return" and "Decline the return" pressed for one return at the same moment:
   * exactly one is made, the others are told that the order moved, and no refund or credit note comes unless the
   * refund won, and no units stay held unless the replacement won.
   */
  @Test
  void aReplacementAnAcceptAndADeclineAtOnceMakeExactlyOne() throws Exception {
    List<String> winners = new ArrayList<>();
    for (int round = 0; round < 6; round++) {
      Paid paid = accepting.askedAndPaid(shopper);
      Placed order = paid.order();
      int held = cancelling.held();

      List<Answer> answers =
          race(
              List.of(
                  () -> replacing.replace(order, List.of(1), null, UUID.randomUUID()),
                  () -> accepting.accept(order, List.of(1), null, UUID.randomUUID()),
                  () -> accepting.returning.decline(order, WHY_NOT, UUID.randomUUID())));

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).as("exactly one").hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("order_status_changed");
              });
      Facts facts = replacing.factsOf(order);
      if (answers.get(0).status() == 200) {
        winners.add("replacement");
        assertReplacedOnce(order);
        assertThat(cancelling.held()).isEqualTo(held + 1);
      } else {
        winners.add(answers.get(1).status() == 200 ? "refund" : "decline");
        assertThat(facts.replacement()).isEqualTo("-");
        assertThat(facts.holding()).as("the replacement gave back what it held").isEmpty();
        assertThat(facts.emails()).isZero();
        assertThat(cancelling.held()).isEqualTo(held);
        if (answers.get(1).status() == 200) {
          assertThat(facts.status()).isEqualTo("RETURNED");
          assertThat(facts.creditNotes()).containsExactly("RETURNED");
          assertThat(facts.refunds()).hasSize(1);
        } else {
          assertThat(facts.status()).isEqualTo("DELIVERED");
          assertThat(facts.creditNotes()).isEmpty();
          assertThat(facts.refunds()).isEmpty();
          assertThat(facts.checked()).isEmpty();
        }
      }
    }
    assertThat(winners).as("whoever won, the rules held").hasSize(6);
  }

  /**
   * R4: two returns of two orders, and one free unit of the phone: one replacement gets it, and the other is told that
   * the shop has too few, and holds nothing.
   */
  @Test
  void twoReplacementsForTheLastUnitGetOne() throws Exception {
    for (int round = 0; round < 3; round++) {
      // The round before left none free, and the checkout sells only units that are.
      cancelling.leaveFree(5);
      Placed first = accepting.askedAndPaid(shopper).order();
      Placed second = accepting.askedAndPaid(shopper).order();
      cancelling.leaveFree(1);
      int held = cancelling.held();

      List<Answer> answers =
          race(
              List.of(
                  () -> replacing.replace(first, List.of(0), WHY_NOT, UUID.randomUUID()),
                  () -> replacing.replace(second, List.of(0), WHY_NOT, UUID.randomUUID())));

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      Answer lost = answers.stream().filter(answer -> answer.status() != 200).findFirst().orElseThrow();
      assertThat(lost.status()).as(lost.body()).isEqualTo(409);
      assertThat(lost.code()).isEqualTo("replacement_out_of_stock");
      Placed won = answers.get(0).status() == 200 ? first : second;
      Placed waits = won == first ? second : first;
      assertReplacedOnce(won);
      assertThat(replacing.factsOf(waits).status()).isEqualTo("RETURN_REQUESTED");
      assertThat(replacing.reservationsOf(waits)).containsExactly("CONSUMED");
      assertThat(cancelling.held()).isEqualTo(held + 1);
      assertThat(cancelling.free()).isZero();
    }
  }

  /**
   * R5: one key sent twice at once with other units, as only a mistake of the page does: one is made, the other is
   * told that the key came with other units, and the units held for the replacement stay held.
   */
  @Test
  void oneKeyWithOtherUnitsAtOnceKeepsTheReplacementsUnits() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = accepting.askedAndPaid(shopper).order();
      int held = cancelling.held();
      UUID key = UUID.randomUUID();

      List<Answer> answers =
          race(
              List.of(
                  () -> replacing.replace(order, List.of(1), null, key),
                  () -> replacing.replace(order, List.of(0), WHY_NOT, key)));

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      Answer lost = answers.stream().filter(answer -> answer.status() != 200).findFirst().orElseThrow();
      assertThat(lost.status()).as(lost.body()).isEqualTo(400);
      assertThat(lost.code()).isEqualTo("move_key_reused");
      Facts facts = assertReplacedOnce(order);
      assertThat(facts.replacement()).isEqualTo("COMMITTED");
      assertThat(cancelling.held()).isEqualTo(held + 1);
    }
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One move, one record of what came back, one replacement held, one return of the units, one email, no money. */
  private Facts assertReplacedOnce(Placed order) {
    Facts facts = replacing.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_DUE");
    assertThat(facts.moves()).last().isEqualTo("RETURN_REQUESTED REPLACEMENT_DUE ADMIN");
    assertThat(facts.moves()).filteredOn(move -> move.startsWith("RETURN_REQUESTED ")).hasSize(1);
    assertThat(facts.parcels()).containsExactly("DELIVERED true false");
    assertThat(facts.invoices()).isOne();
    assertThat(facts.creditNotes()).isEmpty();
    assertThat(facts.stock()).isEqualTo("RETURNED");
    assertThat(facts.holding()).hasSize(1).allSatisfy(line -> assertThat(line).startsWith("COMMITTED "));
    assertThat(facts.replacement()).isEqualTo("COMMITTED");
    assertThat(facts.checked()).hasSize(1);
    assertThat(facts.unitsBack()).hasSizeLessThanOrEqualTo(1);
    assertThat(facts.refunds()).isEmpty();
    assertThat(facts.emails()).isOne();
    assertThat(facts.returnedEmails()).isZero();
    for (String listener :
        List.of("order.hold_replacement_stock", "order.restock_replaced_order", "order.replacement_due_email")) {
      assertThat(cancelling.published(listener, order)).as(listener).isOne();
    }
    for (String listener :
        List.of("order.credit_returned_order", "order.refund_returned_order", "order.order_returned_email")) {
      assertThat(cancelling.published(listener, order)).as(listener).isZero();
    }
    return facts;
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
