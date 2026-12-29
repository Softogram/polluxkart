package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.internal.paper.InvoicePrinter;
import com.polluxkart.invoice.internal.persistence.ChallanPdfBook;
import com.polluxkart.invoice.internal.persistence.CreditNotePdfBook;
import com.polluxkart.invoice.internal.persistence.InvoicePdfBook;
import com.polluxkart.invoice.internal.persistence.PdfBook;
import com.polluxkart.invoice.internal.persistence.PdfBook.Found;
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
 * The one PDF of each invoice (#156), of each credit note (#388) and of each delivery challan (#434). It is made after
 * the paper is issued, or when somebody asks for it first, and then never again: whoever asks gets the stored file,
 * checked against its SHA-256.
 *
 * <p>No transaction is open here, because the store may be at Amazon. The file is stored first and written down after
 * it. A stop in between loses nothing: the next try makes the same bytes, and so the same file.
 */
@Service
public class InvoicePdfs {

  private static final Logger LOG = LoggerFactory.getLogger(InvoicePdfs.class);

  private final InvoicePdfBook invoices;
  private final CreditNotePdfBook creditNotes;
  private final ChallanPdfBook challans;
  private final InvoicePrinter printer;
  private final InvoiceStore store;
  private final Clock clock;

  InvoicePdfs(
      InvoicePdfBook invoices,
      CreditNotePdfBook creditNotes,
      ChallanPdfBook challans,
      InvoicePrinter printer,
      InvoiceStore store,
      Clock clock) {
    this.invoices = invoices;
    this.creditNotes = creditNotes;
    this.challans = challans;
    this.printer = printer;
    this.store = store;
    this.clock = clock;
  }

  /** @param name for the file on the reader's computer. It names the paper, and no person */
  public record File(String name, byte[] pdf) {}

  /** Makes the PDF of this order's invoice, credit note or challan, if it has none yet. */
  void make(PaperKind kind, OrderId order) {
    Found paper = existing(kind, bookOf(kind).of(order));
    if (paper.sha256() == null) {
      make(kind, paper);
    }
  }

  /**
   * The PDF of this order's invoice, credit note or challan. Whoever calls it has checked who asks.
   *
   * @throws ServiceException {@code invoice_not_found}, {@code credit_note_not_found} or {@code challan_not_found} when
   *     the order has none, and {@code invoice_unavailable}, {@code credit_note_unavailable} or {@code
   *     challan_unavailable} when the store does not answer
   */
  File of(PaperKind kind, OrderId order) {
    return file(kind, existing(kind, bookOf(kind).of(order)));
  }

  /**
   * The same for the paper with this number, such as PK/26-27/000123, CN/26-27/000012 or DC/26-27/000001. Only admins
   * may ask by number.
   */
  public File numbered(String number) {
    var kind = PaperKind.numbered(number);
    return file(kind, existing(kind, bookOf(kind).numbered(number)));
  }

  private PdfBook bookOf(PaperKind kind) {
    return switch (kind) {
      case INVOICE -> invoices;
      case CREDIT_NOTE -> creditNotes;
      case CHALLAN -> challans;
    };
  }

  private byte[] print(PaperKind kind, Found paper) {
    return switch (kind) {
      case INVOICE -> printer.print(invoices.printed(paper.id()));
      case CREDIT_NOTE -> printer.print(creditNotes.printed(paper.id()));
      case CHALLAN -> printer.print(challans.printed(paper.id()));
    };
  }

  private static Found existing(PaperKind kind, Optional<Found> paper) {
    return paper.orElseThrow(() -> new ServiceException(kind.notFound, "no such paper"));
  }

  private File file(PaperKind kind, Found paper) {
    String sha256 = paper.sha256() == null ? make(kind, paper) : paper.sha256();
    byte[] pdf;
    try {
      pdf = store.get(nameOf(sha256));
    } catch (IOException e) {
      throw unavailable(kind, paper, e);
    }
    if (!sha256.equals(sha256(pdf))) {
      LOG.atError()
          .addKeyValue("event", kind.changed())
          .addKeyValue(kind.keyInLogs(), paper.number())
          .log("the stored PDF of a paper is not the one that was made");
      throw new ServiceException(kind.unavailable, "the file does not fit its SHA-256");
    }
    return new File(kind.fileNameOf(paper.number()), pdf);
  }

  /** Returns the SHA-256 of the PDF that the paper has from now on. */
  private String make(PaperKind kind, Found paper) {
    byte[] pdf = print(kind, paper);
    String made = sha256(pdf);
    try {
      store.put(nameOf(made), pdf);
    } catch (IOException e) {
      throw unavailable(kind, paper, e);
    }
    String holds = bookOf(kind).save(paper.id(), made, clock.instant());
    LOG.atInfo()
        .addKeyValue("event", kind.stored())
        .addKeyValue(kind.keyInLogs(), paper.number())
        .addKeyValue("bytes", pdf.length)
        .log("the PDF of a paper is stored");
    return holds;
  }

  private static ServiceException unavailable(PaperKind kind, Found paper, IOException e) {
    return new ServiceException(kind.unavailable, "the store did not answer for " + paper.number(), e);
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
