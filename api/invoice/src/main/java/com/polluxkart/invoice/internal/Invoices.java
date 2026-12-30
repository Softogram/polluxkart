package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoiceIssued;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.api.StoreTaxDetails;
import com.polluxkart.invoice.internal.persistence.InvoiceBook;
import com.polluxkart.invoice.internal.persistence.StoreSettings;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issues the invoices of the shop, and tells other services about them and about the seller (#155), and about the
 * credit notes (#157) and the delivery challans (#434). It never gives out the signature.
 */
@Service
class Invoices implements InvoiceApi {

  private final StoreSettings store;
  private final InvoiceBook book;
  private final InvoicePdfs pdfs;
  private final CreditNotes creditNotes;
  private final Challans challans;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  Invoices(
      StoreSettings store,
      InvoiceBook book,
      InvoicePdfs pdfs,
      CreditNotes creditNotes,
      Challans challans,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.store = store;
    this.book = book;
    this.pdfs = pdfs;
    this.creditNotes = creditNotes;
    this.challans = challans;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  @Override
  public StoreTaxDetails taxDetails() {
    SavedSettings now = store.read();
    TaxSettings settings = now.typed().settings();
    TaxSettings.Details details = settings.details();
    return new StoreTaxDetails(
        settings.state(),
        details == null
            ? null
            : new StoreTaxDetails.Seller(
                details.legalName(),
                details.gstin(),
                details.addressLine1(),
                details.addressLine2(),
                details.city(),
                details.pincode()),
        now.complete());
  }

  @Override
  public List<IssuedInvoice> invoicesOf(List<OrderId> orders) {
    return book.of(orders);
  }

  @Override
  public List<IssuedInvoice> invoicesAfter(@Nullable String after, int most) {
    if (most < 1 || most > 500) {
      throw new IllegalArgumentException("a page has 1 to 500 invoices, not " + most);
    }
    return book.after(after, most);
  }

  @Override
  public void requireIssuable(OrderId order, IndianState shop) {
    if (!book.of(List.of(order)).isEmpty()) {
      return;
    }
    SavedSettings saved = store.read();
    TaxSettings settings = saved.typed().settings();
    requireComplete(settings, saved.signature());
    requireState(settings, shop, order.value().toString());
    var year = FinancialYear.of(clock.instant());
    InvoiceNumber.of(settings.details().prefix(), year, book.lastNumberOf(year) + 1);
  }

  @Override
  public InvoicePdf pdfOf(OrderId order) {
    return pdfOf(PaperKind.INVOICE, order);
  }

  @Override
  public InvoicePdf creditNotePdfOf(OrderId order) {
    return pdfOf(PaperKind.CREDIT_NOTE, order);
  }

  @Override
  public InvoicePdf challanPdfOf(OrderId order) {
    return pdfOf(PaperKind.CHALLAN, order);
  }

  private InvoicePdf pdfOf(PaperKind kind, OrderId order) {
    InvoicePdfs.File file = pdfs.of(kind, order);
    return new InvoicePdf(file.name(), Base64.getEncoder().encodeToString(file.pdf()));
  }

  @Override
  public IssuedCreditNote issueCreditNote(OrderId order, CreditNoteReason reason) {
    return creditNotes.issue(order, reason);
  }

  @Override
  public List<IssuedCreditNote> creditNotesOf(List<OrderId> orders) {
    return creditNotes.of(orders);
  }

  @Override
  public IssuedChallan issueChallan(OrderId order) {
    return challans.issue(order);
  }

  @Override
  public void requireChallanIssuable(OrderId order) {
    challans.requireIssuable(order);
  }

  @Override
  public List<IssuedChallan> challansOf(List<OrderId> orders) {
    return challans.of(orders);
  }

  @Override
  public IssuedInvoice issue(IssueInvoice asked) {
    return Objects.requireNonNull(transaction.execute(status -> issued(asked)));
  }

  /**
   * Whoever issues holds the settings first, and an admin who changes them waits for the same row. So invoices are
   * issued one after another: each sees the last number, and whether its order has an invoice. The number, the invoice
   * and its lines are saved together or not at all. The signature is held only so that its picture stays until it is
   * copied.
   */
  private IssuedInvoice issued(IssueInvoice asked) {
    TaxSettings.Saved typed = store.hold();
    List<IssuedInvoice> before = book.of(List.of(asked.order()));
    if (!before.isEmpty()) {
      return before.getFirst();
    }
    Signature signature = store.holdSignature();
    TaxSettings settings = typed.settings();
    requireComplete(settings, signature);
    requireState(settings, asked.shop(), asked.orderNumber());
    // Taken while holding the lock, so that the dates follow the numbers. The database keeps microseconds and rounds
    // the rest, which could carry the last moment of a year into the next one.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var year = FinancialYear.of(now);
    long running = book.lastNumberOf(year) + 1;
    String number = InvoiceNumber.of(settings.details().prefix(), year, running);
    book.save(new NewInvoice(number, year, running, now, settings.details(), signature.sha256(), asked));
    events.publishEvent(new InvoiceIssued(asked.order(), number, now));
    return new IssuedInvoice(asked.order(), number, now, asked.buyer(), asked.total());
  }

  private static void requireComplete(TaxSettings settings, Signature signature) {
    if (!SavedSettings.complete(settings, signature)) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_SETTINGS_INCOMPLETE, "the tax details or the signature are missing");
    }
  }

  private static void requireState(TaxSettings settings, IndianState shop, String order) {
    if (settings.state() != shop) {
      throw new ServiceException(
          InvoiceErrorCode.INVOICE_STATE_CHANGED,
          "order %s was taxed from %s, and the shop is in %s".formatted(order, shop, settings.state()));
    }
  }
}
