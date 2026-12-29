package com.polluxkart.invoice.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/**
 * What an admin meets in the tax settings, where each code begins with the field of the form that it is about, and
 * when a paper cannot be issued. A shopper meets only those of the PDFs of an invoice and of a credit note.
 */
public enum InvoiceErrorCode implements ErrorCode {
  STATE_CHARGES_UTGST(
      ErrorCategory.INVALID_ARGUMENT, "A shop in this union territory charges UTGST, which is not built"),
  GSTIN_MISTYPED(ErrorCategory.INVALID_ARGUMENT, "The last character of the GSTIN does not fit the others"),
  GSTIN_OF_ANOTHER_STATE(
      ErrorCategory.INVALID_ARGUMENT, "The first two digits of the GSTIN are not those of the state"),
  SIGNATURE_UNREADABLE(ErrorCategory.INVALID_ARGUMENT, "The signature is not a whole JPEG picture"),
  SIGNATURE_WRONG_SIZE(
      ErrorCategory.INVALID_ARGUMENT, "The longer side of the signature has 200 to 600 pixels"),
  SIGNATURE_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no signature yet"),
  /** The numbers of credit notes or of delivery challans begin with it, and two series must never meet. */
  INVOICE_PREFIX_RESERVED(
      ErrorCategory.INVALID_ARGUMENT, "This prefix is the one of credit notes or of delivery challans"),
  INVOICE_PREFIX_IN_USE(
      ErrorCategory.FAILED_PRECONDITION, "This financial year has invoices with another prefix"),
  // These refuse to issue an invoice.
  INVOICE_SETTINGS_INCOMPLETE(
      ErrorCategory.FAILED_PRECONDITION, "The tax settings lack something that an invoice says"),
  INVOICE_STATE_CHANGED(
      ErrorCategory.FAILED_PRECONDITION, "The shop is registered in another state than the order was taxed from"),
  INVOICE_NUMBERS_USED_UP(
      ErrorCategory.FAILED_PRECONDITION, "The next invoice number would have more than 16 signs"),
  /** A credit note took the invoice back, so nothing stands that a replacement could replace (#434). */
  INVOICE_TAKEN_BACK(
      ErrorCategory.FAILED_PRECONDITION, "A credit note took this invoice back, so it gets no delivery challan"),
  // These answer whoever asks for the PDF of one.
  /** The order was not shipped yet, or no invoice has this number. */
  INVOICE_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such invoice"),
  /** The store of the files does not answer. The same request a moment later may get the file. */
  INVOICE_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "The invoice cannot be fetched just now"),
  /** The invoice of the order stands, or no credit note has this number. */
  CREDIT_NOTE_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such credit note"),
  /** As {@link #INVOICE_UNAVAILABLE}. */
  CREDIT_NOTE_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "The credit note cannot be fetched just now"),
  /** The order was not replaced, or no delivery challan has this number (#434). */
  CHALLAN_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such delivery challan"),
  /** As {@link #INVOICE_UNAVAILABLE}. */
  CHALLAN_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "The delivery challan cannot be fetched just now");

  private final ErrorCategory category;
  private final String title;

  InvoiceErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
