package com.polluxkart.order.internal;

import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The GST invoice of an order, for whoever may see that order (#156). invoice knows no shopper, so this is the one
 * place that checks whose order it is before invoice is asked for the file.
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

  /**
   * The PDF of the invoice of this shopper's order.
   *
   * @throws ServiceException {@code order_not_found} when no order has this number, and when it is another shopper's,
   *     alike, so that nobody learns that it exists; invoice is not asked then. {@code invoice_not_found} when the
   *     order has no invoice yet, and {@code invoice_unavailable} when the file cannot be fetched just now
   */
  public InvoicePdf pdf(UserId shopper, String number) {
    OrderId order =
        book.own(shopper, number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no such order of this shopper"));
    return invoices.pdfOf(order);
  }
}
