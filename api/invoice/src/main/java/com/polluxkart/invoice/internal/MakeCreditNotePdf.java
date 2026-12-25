package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.CreditNoteIssued;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Makes the PDF as soon as a credit note is issued (#388), after its transaction, as {@link MakeInvoicePdf} does for an
 * invoice. So an order is taken back also while the store does not answer. A repeat changes nothing.
 */
@Component
class MakeCreditNotePdf {

  private final InvoicePdfs pdfs;

  MakeCreditNotePdf(InvoicePdfs pdfs) {
    this.pdfs = pdfs;
  }

  @ApplicationModuleListener(id = "invoice.make_credit_note_pdf", propagation = Propagation.NOT_SUPPORTED)
  void on(CreditNoteIssued issued) {
    pdfs.make(PaperKind.CREDIT_NOTE, issued.order());
  }
}
