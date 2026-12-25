package com.polluxkart.invoice.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

/** The shop as a seller, and the GST invoices and credit notes that it issued. */
public interface InvoiceApi {

  /**
   * The shop's tax details as they are now. Read them anew each time, because an admin may change them at any moment.
   * Whoever needs them later too keeps a copy, as an order keeps the state that its GST was worked out from.
   */
  StoreTaxDetails taxDetails();

  /**
   * Issues the one invoice of an order, with the next number of the financial year. Safe to repeat: an order that has
   * its invoice gets that one again, whatever changed since.
   *
   * <p>Nothing takes an invoice back, so ask for it only when the goods leave.
   *
   * @throws com.polluxkart.shared.ServiceException {@code invoice_settings_incomplete} while the shop's tax settings
   *     lack something, {@code invoice_state_changed} when the shop is registered in another state than the order was
   *     taxed from, and {@code invoice_numbers_used_up} when no number of 16 signs is left. Nothing is issued then, and
   *     no number is lost
   */
  IssuedInvoice issue(IssueInvoice invoice);

  /**
   * The invoices of these orders, the oldest first. An order that was not shipped has none. invoice knows no shopper:
   * the caller names the orders, and has checked who asks.
   */
  List<IssuedInvoice> invoicesOf(List<OrderId> orders);

  /**
   * The PDF of this order's invoice, always the same file. invoice knows no shopper: the caller has checked that the
   * order belongs to whoever asks.
   *
   * @throws com.polluxkart.shared.ServiceException {@code invoice_not_found} when the order has no invoice yet, and
   *     {@code invoice_unavailable} when the file cannot be fetched just now
   */
  InvoicePdf pdfOf(OrderId order);

  /**
   * Takes the whole invoice of an order back with one credit note, which has the invoice's lines and amounts, and the
   * next number of the credit notes' own series. The invoice and its PDF stay as they are. Safe to repeat: an order
   * that has its credit note gets that one again, also with another reason.
   *
   * <p>Nothing takes a credit note back, so ask for it only once the goods are in the shop again.
   *
   * @throws com.polluxkart.shared.ServiceException {@code invoice_not_found} when the order has no invoice, and {@code
   *     invoice_numbers_used_up} when no number of 16 signs is left. Nothing is issued then, and no number is lost
   */
  IssuedCreditNote issueCreditNote(OrderId order, CreditNoteReason reason);

  /**
   * The credit notes of these orders, the oldest first. An order whose invoice stands has none. invoice knows no
   * shopper: the caller names the orders, and has checked who asks.
   */
  List<IssuedCreditNote> creditNotesOf(List<OrderId> orders);
}
