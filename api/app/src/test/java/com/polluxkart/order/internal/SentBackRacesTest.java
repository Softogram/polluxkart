package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.SendingBack.assertSentBack;
import static com.polluxkart.order.internal.Shipping.append;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.SendingBack.Facts;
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
 * Admins who record one order as come back at the same moment, or one as come back and another as delivered (#152): one
 * move, one record of what came back, one parcel marked, one credit note, one return of the units, each refund once and
 * one email, whatever arrives. Every race starts behind one gate and runs several rounds. The ids are those of
 * docs/design/test/issue-152-returned-to-origin.md.
 */
@IntegrationTest
class SentBackRacesTest {

  private static final int AT_ONCE = 10;

  private static final List<String> SHIPPED_IN_CASH =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private SendingBack sendingBack;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    sendingBack = new SendingBack(shop, people, port);
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    sendingBack.tidyUp();
  }

  /**
   * R1: a page that sends one press ten times at once, with one key, records the order back once, and every answer is
   * the first. Paid online, so that its refund is once too.
   */
  @Test
  void tenRequestsWithOneKeyRecordTheParcelBackOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Paid paid = sendingBack.shippedAndPaid(sendingBack.cancelling.shopper());
      Placed order = paid.order();
      UUID key = UUID.randomUUID();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> sendingBack.sendBack(order, List.of(1), null, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertSentBack(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      Facts facts = assertSentBackOnce(order);
      assertThat(facts.refunds()).singleElement().asString().endsWith(" PROCESSED SENT_BACK");
      assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    }
  }

  /** R2: ten pages at once, each with its own key: one records the parcel back, and nine are told that it moved. */
  @Test
  void tenRequestsWithTenKeysRecordTheParcelBackOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = sendingBack.shippedInCash(sendingBack.cancelling.shopper());
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        // Every second page wrote off the unit: the one that wins is the one whose check is kept.
        boolean writesOff = i % 2 == 1;
        calls.add(
            () ->
                sendingBack.sendBack(
                    order, List.of(writesOff ? 0 : 1), writesOff ? "Its screen is cracked." : null, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("order_status_changed");
              });
      Facts facts = assertSentBackOnce(order);
      assertThat(facts.unitsBack()).hasSize(facts.checked().equals(List.of("1 1")) ? 1 : 0);
    }
  }

  /**
   * R3: "came back" and "delivered" pressed for one shipped order at the same moment: exactly one of the two is made,
   * the other is told that the order moved, and the parcel follows the one that won.
   */
  @Test
  void aParcelBackAndADeliveryAtOnceMakeExactlyOne() throws Exception {
    for (int round = 0; round < 10; round++) {
      Placed order = sendingBack.shippedInCash(sendingBack.cancelling.shopper());

      List<Answer> answers =
          race(
              List.of(
                  () -> sendingBack.sendBack(order, List.of(1), null, UUID.randomUUID()),
                  () -> sendingBack.delivering.deliver(order, UUID.randomUUID())));

      Answer sentBack = answers.get(0);
      Answer delivered = answers.get(1);
      assertThat(sentBack.status() == 200 ^ delivered.status() == 200).as("exactly one").isTrue();
      Answer lost = sentBack.status() == 200 ? delivered : sentBack;
      assertThat(lost.status()).as(lost.body()).isEqualTo(409);
      assertThat(lost.code()).isEqualTo("order_status_changed");
      if (sentBack.status() == 200) {
        assertSentBack(sentBack, order);
        assertSentBackOnce(order);
      } else {
        assertDelivered(delivered, order);
        Facts facts = sendingBack.factsOf(order);
        assertThat(facts.status()).isEqualTo("DELIVERED");
        assertThat(facts.parcels()).containsExactly("DELIVERED true false");
        assertThat(facts.creditNotes()).isEmpty();
        assertThat(facts.stock()).isEqualTo("CONSUMED");
        assertThat(facts.checked()).isEmpty();
        assertThat(facts.emails()).isZero();
      }
    }
  }

  // ------------------------------------------------------------------------------------------------ helpers

  /** One move, one record of what came back, one parcel marked, one credit note, one return of the units, one email. */
  private Facts assertSentBackOnce(Placed order) {
    Facts facts = sendingBack.factsOf(order);
    assertThat(facts.status()).isEqualTo("RTO");
    assertThat(facts.moves()).last().isEqualTo("SHIPPED RTO ADMIN");
    assertThat(facts.moves()).filteredOn(move -> move.endsWith(" RTO ADMIN")).hasSize(1);
    assertThat(facts.parcels()).containsExactly("SENT_BACK false true");
    assertThat(facts.creditNotes()).containsExactly("SENT_BACK");
    assertThat(facts.stock()).isEqualTo("SENT_BACK");
    assertThat(facts.checked()).hasSize(1);
    assertThat(facts.unitsBack()).hasSizeLessThanOrEqualTo(1);
    assertThat(facts.emails()).isOne();
    for (String listener :
        List.of(
            "order.parcel_sent_back",
            "order.credit_sent_back_order",
            "order.restock_sent_back_order",
            "order.refund_sent_back_order",
            "order.order_sent_back_email")) {
      assertThat(sendingBack.cancelling.published(listener, order)).as(listener).isOne();
    }
    if (facts.payment().equals("COD_PENDING")) {
      assertThat(facts.moves()).isEqualTo(append(SHIPPED_IN_CASH, "SHIPPED RTO ADMIN"));
      assertThat(facts.refunds()).isEmpty();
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
