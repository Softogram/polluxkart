package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.ShippingReplacements.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.internal.Cancelling.Shopper;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

/**
 * The replacement's units, which the acceptance of its return held and its listener committed (#403), were given back
 * before the replacement left: as the sweeper does when that listener never ran within the hold, or as somebody did by
 * mistake. Shipping holds every unit again, once for all presses, or says that too few are free (#435). The ids are
 * those of docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReplacementStockTest {

  private static final int AT_ONCE = 4;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private InventoryApi inventory;

  private ShippingReplacements shipping;
  private Cancelling cancelling;
  private Shopper shopper;
  private ExecutorService threads;

  @BeforeEach
  void start() {
    shipping = new ShippingReplacements(shop, people, port);
    cancelling = shipping.cancelling;
    shopper = cancelling.shopper();
    threads = Executors.newFixedThreadPool(AT_ONCE);
  }

  @AfterEach
  void stop() throws InterruptedException {
    threads.shutdownNow();
    assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    shipping.tidyUp();
  }

  /**
   * K1: the step holds every unit again, commits the new reservation, names it in the request and sells it; the first
   * stays given back, and the alarm's line names it.
   */
  @Test
  void unitsThatWereGivenBackAreHeldAgainAndLeaveOnce(CapturedOutput output) {
    Placed order = shipping.dueInCash(shopper);
    int held = cancelling.held();
    int onHand = shipping.accepting.onHand(cancelling.sku());
    ReservationId first = new ReservationId(shipping.replacementStockOf(order));
    inventory.release(first);

    shipping.shipped(order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.reservations()).containsExactly("RETURNED", "RELEASED", "CONSUMED");
    assertThat(shipping.requestedStockOf(order)).isNotNull().isNotEqualTo(first.value());
    assertThat(shipping.replacementStockOf(order)).as("the replacement names what was held first").isEqualTo(first.value());
    assertThat(cancelling.held()).as("the units are held by nobody").isEqualTo(held - 1);
    assertThat(shipping.accepting.onHand(cancelling.sku())).as("and left once").isEqualTo(onHand - 1);
    assertThat(Logs.withEvent(output, "replacement_stock_held_again"))
        .anySatisfy(
            line -> {
              assertThat(line.path("orderId").asString()).isEqualTo(order.id().value().toString());
              assertThat(line.path("reservationId").asString()).isEqualTo(first.value().toString());
              assertThat(line.path("status").asString()).isEqualTo("RELEASED");
            });
  }

  /**
   * K2: given back, and too few units are free: {@code replacement_out_of_stock}, no request and no challan, and
   * nothing is held. Once units arrive, the next press ships.
   */
  @Test
  void unitsThatAreNotThereAnyMoreStopTheShippingUntilTheyArrive() {
    Placed order = shipping.dueInCash(shopper);
    inventory.release(new ReservationId(shipping.replacementStockOf(order)));
    cancelling.leaveFree(0);
    Facts before = shipping.factsOf(order);
    int held = cancelling.held();

    assertRefused(shipping.ship(order, "AGAIN-K2", UUID.randomUUID()), 409, "replacement_out_of_stock");

    assertThat(shipping.factsOf(order)).isEqualTo(before);
    assertThat(before.requests()).isEmpty();
    assertThat(before.challans()).isEmpty();
    assertThat(before.reservations()).containsExactly("RETURNED", "RELEASED");
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(cancelling.free()).isZero();

    cancelling.leaveFree(1);
    assertShipped(shipping.ship(order, "AGAIN-K2", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.reservations()).containsExactly("RETURNED", "RELEASED", "CONSUMED");
    assertThat(cancelling.free()).isZero();
  }

  /** K3: given back, and four presses at once with the same parcel: they share one new reservation. */
  @Test
  void pressesAtOnceHoldTheUnitsAgainOnce() throws Exception {
    Placed order = shipping.dueInCash(shopper);
    inventory.release(new ReservationId(shipping.replacementStockOf(order)));
    int held = cancelling.held();
    int onHand = shipping.accepting.onHand(cancelling.sku());
    List<Callable<Answer>> calls = new ArrayList<>();
    for (int i = 0; i < AT_ONCE; i++) {
      calls.add(() -> shipping.ship(order, "AGAIN-K3", UUID.randomUUID()));
    }

    List<Answer> answers = race(calls);

    assertThat(answers).allSatisfy(answer -> assertShipped(answer, order));
    Facts facts = shipping.factsOf(order);
    assertThat(facts.reservations()).containsExactly("RETURNED", "RELEASED", "CONSUMED");
    assertThat(facts.challans()).hasSize(1);
    assertThat(facts.shippedEmails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(shipping.accepting.onHand(cancelling.sku())).isEqualTo(onHand - 1);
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
