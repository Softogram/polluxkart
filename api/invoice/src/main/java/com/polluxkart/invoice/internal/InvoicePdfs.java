package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.internal.paper.InvoicePrinter;
import com.polluxkart.invoice.internal.persistence.InvoicePdfBook;
import com.polluxkart.invoice.internal.persistence.InvoicePdfBook.Found;
import com.polluxkart.invoice.internal.store.InvoiceStore;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The one PDF of each invoice (#156). It is made after the invoice is issued, or when somebody asks for it first, and
 * then never again: whoever asks gets the stored file, checked against its SHA-256.
 *
 * <p>No transaction is open here, because the store may be at Amazon. The file is stored first and written down after
 * it. A stop in between loses nothing: the next try makes the same bytes, and so the same file.
 */
@Service
public class InvoicePdfs {

  private static final Logger LOG = LoggerFactory.getLogger(InvoicePdfs.class);

  private final InvoicePdfBook book;
  private final InvoicePrinter printer;
  private final InvoiceStore store;
  private final Clock clock;

  InvoicePdfs(InvoicePdfBook book, InvoicePrinter printer, InvoiceStore store, Clock clock) {
    this.book = book;
    this.printer = printer;
    this.store = store;
    this.clock = clock;
  }

  /** @param name for the file on the reader's computer. It names the invoice, and no person */
  public record File(String name, byte[] pdf) {}

  /** Makes the PDF of this order's invoice, if it has none yet. */
  void make(OrderId order) {
    Found invoice = existing(book.of(order));
    if (invoice.sha256() == null) {
      make(invoice);
    }
  }

  /**
   * The PDF of this order's invoice. Whoever calls it has checked who asks.
   *
   * @throws ServiceException {@code invoice_not_found} when the order has no invoice, and {@code invoice_unavailable}
   *     when the store does not answer
   */
  File of(OrderId order) {
    return file(existing(book.of(order)));
  }

  /** The same for the invoice with this number, such as PK/26-27/000123. Only admins may ask by number. */
  public File numbered(String number) {
    return file(existing(book.numbered(number)));
  }

  private static Found existing(Optional<Found> invoice) {
    return invoice.orElseThrow(() -> new ServiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "no such invoice"));
  }

  private File file(Found invoice) {
    String sha256 = invoice.sha256() == null ? make(invoice) : invoice.sha256();
    byte[] pdf;
    try {
      pdf = store.get(nameOf(sha256));
    } catch (IOException e) {
      throw unavailable(invoice, e);
    }
    if (!sha256.equals(sha256(pdf))) {
      LOG.atError()
          .addKeyValue("event", "invoice_pdf_changed")
          .addKeyValue("invoice", invoice.number())
          .log("the stored PDF of an invoice is not the one that was made");
      throw new ServiceException(InvoiceErrorCode.INVOICE_UNAVAILABLE, "the file does not fit its SHA-256");
    }
    return new File("invoice-" + invoice.number().replace('/', '-') + ".pdf", pdf);
  }

  /** Returns the SHA-256 of the PDF that the invoice has from now on. */
  private String make(Found invoice) {
    byte[] pdf = printer.print(book.printed(invoice.invoice()));
    String made = sha256(pdf);
    try {
      store.put(nameOf(made), pdf);
    } catch (IOException e) {
      throw unavailable(invoice, e);
    }
    String holds = book.save(invoice.invoice(), made, clock.instant());
    LOG.atInfo()
        .addKeyValue("event", "invoice_pdf_stored")
        .addKeyValue("invoice", invoice.number())
        .addKeyValue("bytes", pdf.length)
        .log("the PDF of an invoice is stored");
    return holds;
  }

  private static ServiceException unavailable(Found invoice, IOException e) {
    return new ServiceException(
        InvoiceErrorCode.INVOICE_UNAVAILABLE, "the store did not answer for invoice " + invoice.number(), e);
  }

  private static String nameOf(String sha256) {
    return sha256 + ".pdf";
  }

  private static String sha256(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has SHA-256", e);
    }
  }
}
