package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.ChallanIssued;
import com.polluxkart.invoice.api.CreditNoteIssued;
import com.polluxkart.invoice.api.InvoiceIssued;
import com.polluxkart.invoice.internal.store.InvoiceStore;
import com.polluxkart.shared.OrderId;
import java.io.IOException;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Hears of each issued invoice, as the maker of its PDF does (#156), of each credit note (#157) and of each delivery
 * challan (#434), and stands before the store of the PDFs. It also lets the issue of chosen orders fail in its last
 * step, when the paper, its lines and its number are written and not yet committed.
 */
@TestConfiguration(proxyBeanMethods = false)
class SeenInvoices {

  /** Every event that arrived after its transaction. */
  static final Queue<InvoiceIssued> SEEN = new ConcurrentLinkedQueue<>();

  static final Queue<CreditNoteIssued> SEEN_CREDIT_NOTES = new ConcurrentLinkedQueue<>();

  static final Queue<ChallanIssued> SEEN_CHALLANS = new ConcurrentLinkedQueue<>();

  static final Set<OrderId> FAILING = ConcurrentHashMap.newKeySet();

  /** While it is true, the store answers nothing, as Amazon on a bad day. */
  static final AtomicBoolean STORE_IS_DOWN = new AtomicBoolean();

  /** While it is set, whoever puts a file into the store waits for it, as at a slow Amazon. */
  static final AtomicReference<CountDownLatch> STORE_IS_SLOW = new AtomicReference<>();

  /** How many wait there. */
  static final AtomicInteger WAITING = new AtomicInteger();

  /** The name of every file that was put into the store. */
  static final Queue<String> STORED = new ConcurrentLinkedQueue<>();

  /** The store of the running shop, behind the two switches of the tests. */
  @Bean
  @Primary
  InvoiceStore watchedStore(@Qualifier("invoiceStore") InvoiceStore real) {
    return new InvoiceStore() {
      @Override
      public void put(String name, byte[] pdf) throws IOException {
        refuse();
        CountDownLatch slow = STORE_IS_SLOW.get();
        if (slow != null) {
          WAITING.incrementAndGet();
          try {
            slow.await();
          } catch (InterruptedException e) {
            throw new IOException(e);
          } finally {
            WAITING.decrementAndGet();
          }
        }
        real.put(name, pdf);
        STORED.add(name);
      }

      @Override
      public byte[] get(String name) throws IOException {
        refuse();
        return real.get(name);
      }

      private void refuse() throws IOException {
        if (STORE_IS_DOWN.get()) {
          throw new IOException("the store does not answer");
        }
      }
    };
  }

  @Bean
  Listener seenInvoices() {
    return new Listener();
  }

  static class Listener {

    @EventListener
    void inTheTransaction(InvoiceIssued event) {
      failFor(event.order());
    }

    @EventListener
    void inTheTransaction(CreditNoteIssued event) {
      failFor(event.order());
    }

    @EventListener
    void inTheTransaction(ChallanIssued event) {
      failFor(event.order());
    }

    private static void failFor(OrderId order) {
      if (FAILING.contains(order)) {
        throw new IllegalStateException("the power went out");
      }
    }

    @ApplicationModuleListener(id = "test.seen_invoice_issued")
    void on(InvoiceIssued event) {
      SEEN.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_credit_note_issued")
    void on(CreditNoteIssued event) {
      SEEN_CREDIT_NOTES.add(event);
    }

    @ApplicationModuleListener(id = "test.seen_challan_issued")
    void on(ChallanIssued event) {
      SEEN_CHALLANS.add(event);
    }
  }
}
