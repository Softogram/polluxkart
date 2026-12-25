package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.InvoiceIssued;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Makes the PDF as soon as an invoice is issued (#156), after its transaction. So an order is shipped also while the
 * store does not answer, and this is tried again until it works. A repeat changes nothing.
 */
@Component
class MakeInvoicePdf {

  private final InvoicePdfs pdfs;

  MakeInvoicePdf(InvoicePdfs pdfs) {
    this.pdfs = pdfs;
  }

  @ApplicationModuleListener(id = "invoice.make_pdf", propagation = Propagation.NOT_SUPPORTED)
  void on(InvoiceIssued issued) {
    pdfs.make(PaperKind.INVOICE, issued.order());
  }
}
