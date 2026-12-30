package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.ChallanIssued;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.internal.persistence.ChallanBook;
import com.polluxkart.invoice.internal.persistence.CreditNoteBook;
import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.invoice.internal.persistence.StoreSettings;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the goods of an invoice again, for a replacement, with one delivery challan (#434). A challan is no sale: it
 * carries the goods of the invoice at their taxable value and no GST (Rule 55 of the CGST Rules). The invoice stays as
 * it is.
 */
@Service
class Challans {

  /** What the number of every challan begins with. No invoice may begin with it ({@link TaxSettings#typed}). */
  static final String PREFIX = "DC";

  private final StoreSettings store;
  private final InvoiceBook invoices;
  private final CreditNoteBook creditNotes;
  private final ChallanBook book;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  Challans(
      StoreSettings store,
      InvoiceBook invoices,
      CreditNoteBook creditNotes,
      ChallanBook book,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.store = store;
    this.invoices = invoices;
    this.creditNotes = creditNotes;
    this.book = book;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  List<IssuedChallan> of(List<OrderId> orders) {
    return book.of(orders);
  }

  /**
   * Refuses as {@link #issue} would refuse now, and issues nothing and holds nothing: for the ship step of a replacement
   * (#435), before its request is written. An order that has its challan passes.
   */
  void requireIssuable(OrderId order) {
    if (!book.of(List.of(order)).isEmpty()) {
      return;
    }
    List<IssuedInvoice> ofTheOrder = invoices.of(List.of(order));
    if (ofTheOrder.isEmpty()) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_NOT_FOUND, "order %s has no invoice to send again".formatted(order.value()));
    }
    if (!creditNotes.of(List.of(order)).isEmpty()) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_TAKEN_BACK, "invoice %s was taken back".formatted(ofTheOrder.getFirst().number()));
    }
    SavedSettings saved = store.read();
    TaxSettings settings = saved.typed().settings();
    if (settings.details() == null || !SavedSettings.complete(settings, saved.signature())) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE, "the tax details or the signature are missing");
    }
    var year = FinancialYear.of(clock.instant());
    InvoiceNumber.of(PREFIX, year, book.lastNumberOf(year) + 1);
  }

  IssuedChallan issue(OrderId order) {
    return Objects.requireNonNull(transaction.execute(status -> issued(order)));
  }

  /**
   * Holds the settings first, as whoever issues an invoice or a credit note does. So challans are issued one after
   * another: each sees the last number, and whether its invoice has one already. The consigner is the shop of this
   * moment, because the goods leave now, so the settings and the signature are held until they are copied.
   */
  private IssuedChallan issued(OrderId order) {
    TaxSettings settings = store.hold().settings();
    List<IssuedChallan> before = book.of(List.of(order));
    if (!before.isEmpty()) {
      return before.getFirst();
    }
    List<IssuedInvoice> ofTheOrder = invoices.of(List.of(order));
    if (ofTheOrder.isEmpty()) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_NOT_FOUND, "order %s has no invoice to send again".formatted(order.value()));
    }
    IssuedInvoice invoice = ofTheOrder.getFirst();
    if (!creditNotes.of(List.of(order)).isEmpty()) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_TAKEN_BACK, "invoice %s was taken back".formatted(invoice.number()));
    }
    Signature signature = store.holdSignature();
    TaxSettings.Details details = settings.details();
    if (details == null || !SavedSettings.complete(settings, signature)) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE, "the tax details or the signature are missing");
    }
    // Taken while holding the lock and cut to microseconds, as for an invoice.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var year = FinancialYear.of(now);
    long running = book.lastNumberOf(year) + 1;
    String number = InvoiceNumber.of(PREFIX, year, running);
    var challan =
        new IssuedChallan(
            order,
            number,
            now,
            invoice.number(),
            invoice.issuedAt(),
            book.save(
                new ChallanBook.NewChallan(
                    order,
                    number,
                    year,
                    running,
                    now,
                    settings.state(),
                    details,
                    Objects.requireNonNull(signature.sha256()))));
    events.publishEvent(new ChallanIssued(order, number, now));
    return challan;
  }
}
