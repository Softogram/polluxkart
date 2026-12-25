package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.CreditNoteIssued;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Takes invoices back, each as a whole and with one credit note (#157). The invoice itself stays as it is. */
@Service
class CreditNotes {

  /** What the number of every credit note begins with. No invoice may begin with it ({@link TaxSettings#typed}). */
  static final String PREFIX = "CN";

  private static final Logger LOG = LoggerFactory.getLogger(CreditNotes.class);

  private final StoreSettings store;
  private final InvoiceBook invoices;
  private final CreditNoteBook book;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  CreditNotes(
      StoreSettings store,
      InvoiceBook invoices,
      CreditNoteBook book,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.store = store;
    this.invoices = invoices;
    this.book = book;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  List<IssuedCreditNote> of(List<OrderId> orders) {
    return book.of(orders);
  }

  IssuedCreditNote issue(OrderId order, CreditNoteReason reason) {
    IssuedCreditNote note = Objects.requireNonNull(transaction.execute(status -> issued(order, reason)));
    if (FinancialYear.of(note.invoiceIssuedAt()).isLateForACreditNote(note.issuedAt())) {
      LOG.atWarn()
          .addKeyValue("event", "credit_note_after_deadline")
          .addKeyValue("creditNote", note.number())
          .addKeyValue("invoice", note.invoice())
          .log("this credit note may no longer lower the tax, so the accountant decides");
    }
    return note;
  }

  /**
   * Holds the settings first, as whoever issues an invoice does. So credit notes are issued one after another: each
   * sees the last number, and whether its invoice was taken back already. What the settings say does not matter: the
   * seller is the one of the invoice.
   */
  private IssuedCreditNote issued(OrderId order, CreditNoteReason reason) {
    store.hold();
    List<IssuedCreditNote> before = book.of(List.of(order));
    if (!before.isEmpty()) {
      return before.getFirst();
    }
    List<IssuedInvoice> ofTheOrder = invoices.of(List.of(order));
    if (ofTheOrder.isEmpty()) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_NOT_FOUND, "order %s has no invoice to take back".formatted(order.value()));
    }
    IssuedInvoice invoice = ofTheOrder.getFirst();
    // Taken while holding the lock and cut to microseconds, as for an invoice.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var year = FinancialYear.of(now);
    long running = book.lastNumberOf(year) + 1;
    var note =
        new IssuedCreditNote(
            order,
            InvoiceNumber.of(PREFIX, year, running),
            now,
            invoice.number(),
            invoice.issuedAt(),
            reason,
            invoice.total());
    book.save(note, year, running);
    events.publishEvent(new CreditNoteIssued(order, note.number(), now));
    return note;
  }
}
