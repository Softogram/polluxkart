package com.polluxkart.invoice.internal;

/** What the shop issues, and what the PDF of each is called: in a file's name, in the log, and in a refusal. */
enum PaperKind {
  INVOICE("invoice", "invoice", "invoice", InvoiceErrorCode.INVOICE_NOT_FOUND, InvoiceErrorCode.INVOICE_UNAVAILABLE),
  /** Takes an invoice back (#157). */
  CREDIT_NOTE(
      "credit-note",
      "credit_note",
      "creditNote",
      InvoiceErrorCode.CREDIT_NOTE_NOT_FOUND,
      InvoiceErrorCode.CREDIT_NOTE_UNAVAILABLE);

  private final String inFileNames;
  private final String inEvents;
  private final String inLogs;
  final InvoiceErrorCode notFound;
  final InvoiceErrorCode unavailable;

  PaperKind(
      String inFileNames, String inEvents, String inLogs, InvoiceErrorCode notFound, InvoiceErrorCode unavailable) {
    this.inFileNames = inFileNames;
    this.inEvents = inEvents;
    this.inLogs = inLogs;
    this.notFound = notFound;
    this.unavailable = unavailable;
  }

  /** The kind of the paper with this number. No invoice has the prefix of credit notes, so it is never both. */
  static PaperKind numbered(String number) {
    return number.startsWith(CreditNotes.PREFIX + "/") ? CREDIT_NOTE : INVOICE;
  }

  /** Such as invoice-PK-26-27-000123.pdf. It names the paper, and no person. */
  String fileNameOf(String number) {
    return inFileNames + "-" + number.replace('/', '-') + ".pdf";
  }

  /** The event {@code invoice_pdf_stored} or {@code credit_note_pdf_stored} of the log. */
  String stored() {
    return inEvents + "_pdf_stored";
  }

  /** The event {@code invoice_pdf_changed} or {@code credit_note_pdf_changed} of the log. */
  String changed() {
    return inEvents + "_pdf_changed";
  }

  /** The key of its number in a line of the log. */
  String keyInLogs() {
    return inLogs;
  }
}
