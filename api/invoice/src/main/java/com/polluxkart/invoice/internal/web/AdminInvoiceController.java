package com.polluxkart.invoice.internal.web;

import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.internal.AdminInvoices;
import com.polluxkart.invoice.internal.InvoicePdfs;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Tidy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The issued GST invoices, for admins (#155), each with the credit note that took it back (#157), and the PDFs of both
 * (#156, #388). It only reads: no address changes or deletes one of them.
 */
@RestController
@RequestMapping("/api/v1/admin/invoices")
class AdminInvoiceController {

  private final AdminInvoices invoices;
  private final InvoicePdfs pdfs;

  AdminInvoiceController(AdminInvoices invoices, InvoicePdfs pdfs) {
    this.invoices = invoices;
    this.pdfs = pdfs;
  }

  /**
   * The PDF of any invoice or credit note, to download. Its number PK/26-27/000123 is written as three parts of the
   * address. No invoice begins with CN, so CN/26-27/000012 is always a credit note.
   *
   * @param prefix such as PK, or CN for a credit note
   * @param year such as 26-27
   * @param running such as 000123
   */
  @GetMapping(path = "/{prefix}/{year}/{running}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
  ResponseEntity<byte[]> downloadInvoiceAsAdmin(
      @PathVariable String prefix, @PathVariable String year, @PathVariable String running) {
    InvoicePdfs.File file = pdfs.numbered(String.join("/", prefix, year, running));
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.name()).build().toString())
        .body(file.pdf());
  }

  /**
   * The invoices that match, the newest first, 50 at a time unless asked otherwise. Every filter is optional, and all
   * that are given must hold.
   *
   * @param number a part of the invoice's number, or of the number of its credit note, in any letters. So "CN" finds
   *     every invoice that was taken back
   * @param from the first day of the invoice, in India
   * @param to the last day, in India, which counts in full
   * @param page counts from 1. A page behind the last one has no items
   */
  @GetMapping
  ListView searchInvoicesAsAdmin(
      @RequestParam(required = false) @Nullable @Size(max = 20) String number,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    AdminInvoices.Page found =
        invoices.find(new AdminInvoices.Filter(Tidy.text(number), from, to), page, size);
    return new ListView(
        found.items().stream().map(ListedView::of).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  /**
   * @param page counts from 1, as asked
   * @param totalItems how many invoices match in all
   * @param totalPages 0 when none matches
   */
  record ListView(
      List<ListedView> items, int page, int size, long totalItems, int totalPages) {}

  /**
   * One invoice in the list, as it was issued. It names no person.
   *
   * @param number such as PK/26-27/000123
   * @param issuedAt its date is the day of this moment in India
   * @param orderNumber such as PK2612-00042, which leads to the order's page
   * @param placeOfSupply the state that the goods went to
   * @param totalPaise what the buyer pays, GST included
   * @param gstPaise the GST inside the total
   * @param creditNote the credit note that took the whole invoice back, or null while the invoice stands
   */
  record ListedView(
      String number,
      Instant issuedAt,
      String orderNumber,
      IndianState placeOfSupply,
      long totalPaise,
      long gstPaise,
      @Nullable CreditNoteView creditNote) {

    static ListedView of(AdminInvoices.Listed invoice) {
      return new ListedView(
          invoice.number(),
          invoice.issuedAt(),
          invoice.orderNumber(),
          invoice.placeOfSupply(),
          invoice.total().paise(),
          invoice.gst().paise(),
          CreditNoteView.of(invoice.takenBack()));
    }
  }

  /**
   * The credit note over the whole of an invoice.
   *
   * @param number such as CN/26-27/000012
   * @param issuedAt its date is the day of this moment in India
   * @param late issued after 30 November that follows the financial year of the invoice. The law lets a credit note
   *     lower the tax only until then, so the accountant decides
   */
  record CreditNoteView(String number, Instant issuedAt, CreditNoteReason reason, boolean late) {

    static @Nullable CreditNoteView of(AdminInvoices.@Nullable TakenBack note) {
      return note == null ? null : new CreditNoteView(note.number(), note.issuedAt(), note.reason(), note.late());
    }
  }
}
