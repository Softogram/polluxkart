package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.ShippingReplacements.assertDelivered;
import static com.polluxkart.order.internal.ShippingReplacements.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.ShippingReplacements.Facts;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Admins who ship, or mark delivered, the replacement of one order at the same moment (#435): one challan, one parcel,
 * one sale of the units, one move and one email, whatever arrives. Every race starts behind one gate and runs several
 * rounds. The ids are those of docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
class ReplacementShipRacesTest {

  private static final JsonMapper JSON = new JsonMapper();

  private static final int AT_ONCE = 8;

  private static final int ROUNDS = 3;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private ShippingReplacements shipping;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    shipping = new ShippingReplacements(shop, people, port);
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    shipping.tidyUp();
  }

  /** R1: eight admins at once who typed the same parcel, each with their own key: all see it shipped once. */
  @Test
  void eightPressesWithTheSameParcelShipOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Placed order = shipping.dueInCash(shipping.cancelling.shopper());
      int held = shipping.cancelling.held();
      int onHand = shipping.accepting.onHand(shipping.cancelling.sku());
      String number = "AGAIN-R1-" + round;
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> shipping.ship(order, number, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertShipped(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one shipping for all").hasSize(1);
      assertShippedOnce(order, number, held, onHand);
    }
  }

  /** R2: eight pages at once, each with its own key and parcel: one ships, and seven are told that shipping began. */
  @Test
  void eightPressesWithEightParcelsShipOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Placed order = shipping.dueInCash(shipping.cancelling.shopper());
      int held = shipping.cancelling.held();
      int onHand = shipping.accepting.onHand(shipping.cancelling.sku());
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        String number = "AGAIN-R2-" + round + "-" + i;
        calls.add(() -> shipping.ship(order, number, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      List<Answer> shipped = answers.stream().filter(answer -> answer.status() == 200).toList();
      assertThat(shipped).hasSize(1);
      assertShipped(shipped.getFirst(), order);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isIn("order_being_shipped", "order_status_changed");
              });
      String number =
          JSON.readTree(shipped.getFirst().body()).required("shipment").required("trackingNumber").asString();
      assertShippedOnce(order, number, held, onHand);
    }
  }

  /**
   * R3: a page that sends one shipping eight times at once, with one key, ships once and is answered alike: each
   * press that waited for the order's lock reads the request that the first wrote.
   */
  @Test
  void eightPressesWithOneKeyShipOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Placed order = shipping.dueInCash(shipping.cancelling.shopper());
      int held = shipping.cancelling.held();
      int onHand = shipping.accepting.onHand(shipping.cancelling.sku());
      UUID key = UUID.randomUUID();
      String number = "AGAIN-R3-" + round;
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> shipping.ship(order, number, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertShipped(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertShippedOnce(order, number, held, onHand);
    }
  }

  /**
   * R4: eight admins at once mark the replacement delivered, each with their own key: one move, one parcel delivered
   * and one email; the others are told that the order changed.
   */
  @Test
  void eightPressesOfDeliveredDeliverOnce() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      Placed order = shipping.dueInCash(shipping.cancelling.shopper());
      shipping.shipped(order);
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> shipping.deliver(order, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      List<Answer> delivered = answers.stream().filter(answer -> answer.status() == 200).toList();
      assertThat(delivered).hasSize(1);
      assertDelivered(delivered.getFirst(), order);
      assertThat(answers.stream().filter(answer -> answer.status() != 200))
          .hasSize(AT_ONCE - 1)
          .allSatisfy(
              answer -> {
                assertThat(answer.status()).as(answer.body()).isEqualTo(409);
                assertThat(answer.code()).isEqualTo("order_status_changed");
              });
      Facts facts = shipping.factsOf(order);
      assertThat(facts.status()).isEqualTo("REPLACED");
      assertThat(facts.moves()).filteredOn(move -> move.endsWith(" REPLACED ADMIN")).hasSize(1);
      assertThat(facts.parcels()).containsExactly("AWB-" + order.number() + " DELIVERED", "AGAIN-" + order.number() + " DELIVERED");
      assertThat(facts.replacedEmails()).isOne();
    }
  }

  /** One challan, one parcel of the replacement, one request, one sale, one move and one email. */
  private void assertShippedOnce(Placed order, String number, int held, int onHand) {
    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.moves()).filteredOn(move -> move.endsWith(" REPLACEMENT_SHIPPED ADMIN")).hasSize(1);
    assertThat(facts.challans()).hasSize(1);
    assertThat(facts.parcels()).containsExactly("AWB-" + order.number() + " DELIVERED", number + " IN_TRANSIT");
    assertThat(facts.requests()).containsExactly(number);
    assertThat(facts.reservations()).containsExactly("RETURNED", "CONSUMED");
    assertThat(facts.shippedEmails()).isOne();
    assertThat(shipping.cancelling.held()).as("the unit is held no more").isEqualTo(held - 1);
    assertThat(shipping.accepting.onHand(shipping.cancelling.sku())).as("and left the shop once").isEqualTo(onHand - 1);
  }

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
