package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.InvoiceIssued;
import com.polluxkart.shared.OrderId;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Hears of each issued invoice, as the PDF will (#156), and lets the issue of chosen orders fail in its last step, when
 * the invoice, its lines and its number are written and not yet committed.
 */
@TestConfiguration(proxyBeanMethods = false)
class SeenInvoices {

  /** Every event that arrived after its transaction. */
  static final Queue<InvoiceIssued> SEEN = new ConcurrentLinkedQueue<>();

  static final Set<OrderId> FAILING = ConcurrentHashMap.newKeySet();

  @Bean
  Listener seenInvoices() {
    return new Listener();
  }

  static class Listener {

    @EventListener
    void inTheTransaction(InvoiceIssued event) {
      if (FAILING.contains(event.order())) {
        throw new IllegalStateException("the power went out");
      }
    }

    @ApplicationModuleListener(id = "test.seen_invoice_issued")
    void on(InvoiceIssued event) {
      SEEN.add(event);
    }
  }
}
