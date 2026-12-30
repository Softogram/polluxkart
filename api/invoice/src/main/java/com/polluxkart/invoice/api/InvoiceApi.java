package com.polluxkart.invoice.api;

import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The shop as a seller, and the GST invoices, credit notes and delivery challans that it issued. */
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
   * Checks that {@link #issue} would issue an invoice of this order now, and issues nothing and holds nothing. Ask it
   * before a step that cannot be taken back and that needs the invoice after it, such as shipping (#149). An order
   * that has its invoice passes, as issuing it again gives that one.
   *
   * @param shop the state that the order was taxed from
   * @throws com.polluxkart.shared.ServiceException as {@link #issue} would: {@code invoice_settings_incomplete}, {@code
   *     invoice_state_changed} or {@code invoice_numbers_used_up}
   */
  void requireIssuable(OrderId order, IndianState shop);

  /**
   * The invoices of these orders, the oldest first. An order that was not shipped has none. invoice knows no shopper:
   * the caller names the orders, and has checked who asks.
   */
  List<IssuedInvoice> invoicesOf(List<OrderId> orders);

  /**
   * Every invoice of the shop in the order of their numbers, a page at a time: the year's first, then each after it.
   *
   * @param after the number of the last invoice of the page before, or null for the first page
   * @param most how many at most, from 1 to 500
   */
  List<IssuedInvoice> invoicesAfter(@Nullable String after, int most);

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

  /**
   * The PDF of this order's credit note, always the same file. As for {@link #pdfOf}, the caller has checked that the
   * order belongs to whoever asks.
   *
   * @throws com.polluxkart.shared.ServiceException {@code credit_note_not_found} when the order has no credit note, and
   *     {@code credit_note_unavailable} when the file cannot be fetched just now
   */
  InvoicePdf creditNotePdfOf(OrderId order);

  /**
   * Issues the one delivery challan of this order's invoice, for its replacement (#434): the paper that goes with goods
   * sent again at no charge, with the goods of that invoice and no GST. Asked again, also at the same moment, it gives
   * the same challan. A refusal saves nothing and counts no number. Call it outside a transaction: it holds the lock of
   * every paper until its own transaction ends.
   *
   * <p>invoice cannot know whether the order is replaced. Call it only for an order whose replacement leaves now.
   *
   * @throws com.polluxkart.shared.ServiceException {@code invoice_not_found} when the order has no invoice, {@code
   *     invoice_taken_back} when a credit note took it back, {@code invoice_settings_incomplete} when the shop's details
   *     or signature are missing, and {@code invoice_numbers_used_up} when no number of 16 signs is left this year
   */
  IssuedChallan issueChallan(OrderId order);

  /**
   * Checks that {@link #issueChallan} would issue this order's challan now, and issues nothing and holds nothing. Ask it
   * before a step that cannot be taken back and that needs the challan after it: shipping a replacement (#435). An
   * order that has its challan passes.
   *
   * @throws com.polluxkart.shared.ServiceException as {@link #issueChallan} would: {@code invoice_not_found}, {@code
   *     invoice_taken_back}, {@code invoice_settings_incomplete} or {@code invoice_numbers_used_up}
   */
  void requireChallanIssuable(OrderId order);

  /**
   * The delivery challans of these orders, the oldest first. An order that was not replaced has none. The caller names
   * the orders, and has checked who asks.
   */
  List<IssuedChallan> challansOf(List<OrderId> orders);

  /**
   * The PDF of this order's delivery challan, always the same file. As for {@link #pdfOf}, the caller has checked that
   * the order belongs to whoever asks.
   *
   * @throws com.polluxkart.shared.ServiceException {@code challan_not_found} when the order has no challan, and {@code
   *     challan_unavailable} when the file cannot be fetched just now
   */
  InvoicePdf challanPdfOf(OrderId order);
}
