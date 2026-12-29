package com.polluxkart.order.internal;

import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderPacked;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.api.OrderReplacementShipped;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.api.OrderShipped;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * A listener of every event of a move, as the actions will add theirs. Without one, no event is kept: the shop stores
 * an event for each of its listeners, in the transaction that publishes it. The tests of moves and races share it, and
 * so start one program for both.
 */
@TestConfiguration(proxyBeanMethods = false)
class SeenOrderEvents {

  /** Every event that arrived, in the order in which it arrived. */
  static final Queue<Object> SEEN = new ConcurrentLinkedQueue<>();

  @Bean
  Listener seenOrderEvents() {
    return new Listener();
  }

  static class Listener {

    @ApplicationModuleListener(id = "test.seen_order_confirmed")
    void on(OrderConfirmed event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_packed")
    void on(OrderPacked event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_shipped")
    void on(OrderShipped event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_delivered")
    void on(OrderDelivered event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_sent_back")
    void on(OrderSentBack event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_return_requested")
    void on(OrderReturnRequested event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_returned")
    void on(OrderReturned event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_replacement_due")
    void on(OrderReplacementDue event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_replacement_shipped")
    void on(OrderReplacementShipped event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_replaced")
    void on(OrderReplaced event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_return_declined")
    void on(OrderReturnDeclined event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_order_cancelled")
    void on(OrderCancelled event) {
      SEEN.add(event);
    }
  }
}
