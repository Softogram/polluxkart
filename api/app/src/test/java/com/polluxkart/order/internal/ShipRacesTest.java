package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Shipping.append;
import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Shipping.Facts;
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
 * Admins who ship one order at the same moment (#149): one invoice, one parcel, one sale of the units and one move,
 * whatever arrives. Every race starts behind one gate and runs several rounds. A ship racing an admin's cancel is R3
 * of AdminCancelRacesTest. The ids are those of docs/design/test/issue-149-pack-and-ship.md.
 */
@IntegrationTest
class ShipRacesTest {

  private static final JsonMapper JSON = new JsonMapper();

  private static final int AT_ONCE = 10;

  private static final List<String> SHIPPED =
      List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN", "PACKED SHIPPED ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Shipping shipping;
  private String courier;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    shipping = new Shipping(shop, people, port);
    courier = shipping.courier();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    shipping.tidyUp();
  }

  /** R1: a page that sends one shipping ten times at once, with one key, ships once and is answered alike. */
  @Test
  void tenRequestsWithOneKeyShipOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = shipping.packedInCash();
      int held = shipping.cancelling.held();
      int onHand = shipping.onHand();
      UUID key = UUID.randomUUID();
      String number = "AWB-R1-" + round;
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> shipping.ship(order, courier, number, key));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertShipped(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one answer for all").hasSize(1);
      assertShippedOnce(order, number, held, onHand);
    }
  }

  /** R2: ten pages at once, each with its own key and parcel: one ships, and nine are told that shipping began. */
  @Test
  void tenRequestsWithTenParcelsShipOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = shipping.packedInCash();
      int held = shipping.cancelling.held();
      int onHand = shipping.onHand();
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        String number = "AWB-R2-" + round + "-" + i;
        calls.add(() -> shipping.ship(order, courier, number, UUID.randomUUID()));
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

  /** R3: ten admins at once who typed the same parcel, each with their own key: all see it shipped once. */
  @Test
  void tenRequestsWithTheSameParcelShipOnce() throws Exception {
    for (int round = 0; round < 5; round++) {
      Placed order = shipping.packedInCash();
      int held = shipping.cancelling.held();
      int onHand = shipping.onHand();
      String number = "AWB-R3-" + round;
      List<Callable<Answer>> calls = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        calls.add(() -> shipping.ship(order, courier, number, UUID.randomUUID()));
      }

      List<Answer> answers = race(calls);

      assertThat(answers).allSatisfy(answer -> assertShipped(answer, order));
      assertThat(answers.stream().map(Answer::body).distinct()).as("one shipping for all").hasSize(1);
      assertShippedOnce(order, number, held, onHand);
    }
  }

  /** R5: many orders shipped at once take invoice numbers one after another, without a gap. */
  @Test
  void manyOrdersShippedAtOnceTakeNumbersWithoutAGap() throws Exception {
    List<Placed> orders = new ArrayList<>();
    for (int i = 0; i < AT_ONCE; i++) {
      orders.add(shipping.packedInCash());
    }
    List<Callable<Answer>> calls = new ArrayList<>();
    for (Placed order : orders) {
      calls.add(() -> shipping.ship(order, courier, "AWB-R5-" + order.number(), UUID.randomUUID()));
    }

    List<Answer> answers = race(calls);

    List<Long> running = new ArrayList<>();
    for (int i = 0; i < AT_ONCE; i++) {
      String invoice = assertShipped(answers.get(i), orders.get(i)).required("invoiceNumber").asString();
      running.add(Long.parseLong(invoice.substring(invoice.lastIndexOf('/') + 1)));
    }
    List<Long> sorted = running.stream().sorted().toList();
    for (int i = 1; i < sorted.size(); i++) {
      assertThat(sorted.get(i)).as("no gap and no number twice").isEqualTo(sorted.get(i - 1) + 1);
    }
  }

  /** One invoice, one parcel, one ship request, one sale, one move and one email. */
  private void assertShippedOnce(Placed order, String number, int held, int onHand) {
    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.stock()).isEqualTo("CONSUMED");
    assertThat(facts.moves()).isEqualTo(append(SHIPPED.subList(0, 2), SHIPPED.get(2)));
    assertThat(facts.invoices()).hasSize(1);
    assertThat(facts.shipments()).containsExactly(courier + " " + number);
    assertThat(facts.requests()).containsExactly(courier + " " + number);
    assertThat(facts.emails()).isOne();
    assertThat(shipping.cancelling.held()).as("the unit is held no more").isEqualTo(held - 1);
    assertThat(shipping.onHand()).as("and left the shop once").isEqualTo(onHand - 1);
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
