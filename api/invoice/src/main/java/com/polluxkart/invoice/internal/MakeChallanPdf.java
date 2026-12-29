package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.ChallanIssued;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Makes the PDF as soon as a delivery challan is issued (#434), after its transaction, as {@link MakeInvoicePdf} does
 * for an invoice. So a replacement leaves also while the store does not answer. A repeat changes nothing.
 */
@Component
class MakeChallanPdf {

  private final InvoicePdfs pdfs;

  MakeChallanPdf(InvoicePdfs pdfs) {
    this.pdfs = pdfs;
  }

  @ApplicationModuleListener(id = "invoice.make_challan_pdf", propagation = Propagation.NOT_SUPPORTED)
  void on(ChallanIssued issued) {
    pdfs.make(PaperKind.CHALLAN, issued.order());
  }
}
