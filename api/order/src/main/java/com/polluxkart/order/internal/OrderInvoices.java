package com.polluxkart.order.internal;

import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The GST invoice of an order, and the credit note that took it back (#388), for whoever may see that order (#156).
 * invoice knows no shopper, so this is the one place that checks whose order it is before invoice is asked for a file.
 */
@Service
public class OrderInvoices {

  private final OrderBook book;
  private final InvoiceApi invoices;

  OrderInvoices(OrderBook book, InvoiceApi invoices) {
    this.book = book;
    this.invoices = invoices;
  }

  /** Such as PK/26-27/000123. Null for an order that has no invoice yet, because it was not shipped. */
  public @Nullable String numberFor(OrderId order) {
    return invoices.invoicesOf(List.of(order)).stream().map(IssuedInvoice::number).findFirst().orElse(null);
  }

  /** Such as CN/26-27/000012. Null while no credit note took the invoice of this order back. */
  public @Nullable String creditNoteFor(OrderId order) {
    return invoices.creditNotesOf(List.of(order)).stream().map(IssuedCreditNote::number).findFirst().orElse(null);
  }

  /** Such as DC/26-27/000001. Null while the order has no delivery challan, because no replacement of it left (#435). */
  public @Nullable String challanFor(OrderId order) {
    return invoices.challansOf(List.of(order)).stream().map(IssuedChallan::number).findFirst().orElse(null);
  }

  /**
   * The PDF of the invoice of this shopper's order.
   *
   * @throws ServiceException {@code order_not_found} when no order has this number, and when it is another shopper's,
   *     alike, so that nobody learns that it exists; invoice is not asked then. {@code invoice_not_found} when the
   *     order has no invoice yet, and {@code invoice_unavailable} when the file cannot be fetched just now
   */
  public InvoicePdf pdf(UserId shopper, String number) {
    return invoices.pdfOf(own(shopper, number));
  }

  /**
   * The PDF of the credit note over this shopper's order (#388).
   *
   * @throws ServiceException {@code order_not_found} as for the invoice. {@code credit_note_not_found} when the order
   *     has no credit note, and {@code credit_note_unavailable} when the file cannot be fetched just now
   */
  public InvoicePdf creditNotePdf(UserId shopper, String number) {
    return invoices.creditNotePdfOf(own(shopper, number));
  }

  /**
   * The PDF of the delivery challan that went with the replacement of this shopper's order (#435).
   *
   * @throws ServiceException {@code order_not_found} as for the invoice. {@code challan_not_found} when the order has
   *     no challan, and {@code challan_unavailable} when the file cannot be fetched just now
   */
  public InvoicePdf challanPdf(UserId shopper, String number) {
    return invoices.challanPdfOf(own(shopper, number));
  }

  private OrderId own(UserId shopper, String number) {
    return book.own(shopper, number)
        .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no such order of this shopper"));
  }
}
