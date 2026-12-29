package com.polluxkart.order.internal;

import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.ShipRequests.Numbered;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.OrderId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Once a day, names every GST invoice whose order did not leave the shop (#149): an error line for each, which an alarm
 * looks for (#177). Shipping issues the invoice only after its ship request, and the same parcel finishes a shipping
 * that stopped, so only a shipping that nobody finished, or a change made by hand, leaves one. It changes nothing.
 */
@Component
class InvoicesOfUnshippedOrders implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(InvoicesOfUnshippedOrders.class);

  /** How many invoices are read at a time. */
  static final int PAGE = 500;

  /** A younger invoice is left out, because its shipping may still be at work. */
  static final Duration GRACE = Duration.ofHours(1);

  /** The statuses of an order that left the shop: once shipped, an order never goes back before SHIPPED. */
  static final Set<OrderStatus> LEFT =
      Set.of(
          OrderStatus.SHIPPED,
          OrderStatus.DELIVERED,
          OrderStatus.RTO,
          OrderStatus.RETURN_REQUESTED,
          OrderStatus.RETURNED,
          OrderStatus.REPLACEMENT_DUE,
          OrderStatus.REPLACEMENT_SHIPPED,
          OrderStatus.REPLACED);

  private final InvoiceApi invoices;
  private final ShipRequests orders;
  private final Clock clock;

  InvoicesOfUnshippedOrders(InvoiceApi invoices, ShipRequests orders, Clock clock) {
    this.invoices = invoices;
    this.orders = orders;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "invoices_of_unshipped_orders";
  }

  @Override
  public Duration every() {
    return Duration.ofDays(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofHours(1);
  }

  @Override
  public int run() {
    return run(PAGE);
  }

  /**
   * The same, reading this many invoices at a time.
   *
   * @throws IllegalStateException when a page holds the invoice that it was asked to begin after. The pages would
   *     never end, and each invoice would be counted twice
   */
  int run(int most) {
    Instant before = clock.instant().minus(GRACE);
    int found = 0;
    String after = null;
    while (true) {
      List<IssuedInvoice> page = invoices.invoicesAfter(after, most);
      if (page.isEmpty()) {
        return found;
      }
      String last = after;
      if (last != null && page.stream().anyMatch(invoice -> invoice.number().equals(last))) {
        throw new IllegalStateException("the invoices after " + last + " began with it again");
      }
      Map<OrderId, Numbered> statuses = orders.statusesOf(page.stream().map(IssuedInvoice::order).toList());
      for (IssuedInvoice invoice : page) {
        Numbered order = statuses.get(invoice.order());
        if (invoice.issuedAt().isBefore(before) && (order == null || !LEFT.contains(order.status()))) {
          found++;
          LOG.atError()
              .addKeyValue("event", "invoice_without_shipped_order")
              .addKeyValue("invoiceNumber", invoice.number())
              .addKeyValue("orderNumber", order == null ? null : order.number())
              .addKeyValue("orderStatus", order == null ? null : order.status().name())
              .log("an invoice was issued for an order that did not leave the shop");
        }
      }
      after = page.getLast().number();
    }
  }
}
