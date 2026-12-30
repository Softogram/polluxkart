package com.polluxkart;

import com.polluxkart.audit.api.AuditHistoryApi;
import com.polluxkart.audit.api.PersonalEntry;
import com.polluxkart.cart.api.CartDataApi;
import com.polluxkart.cart.api.SavedCart;
import com.polluxkart.cart.api.SavedWish;
import com.polluxkart.identity.api.AccountData;
import com.polluxkart.identity.api.DataExportApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.notification.api.Suppression;
import com.polluxkart.notification.api.SuppressionsApi;
import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.api.SavedPayback;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.review.api.ReviewDataApi;
import com.polluxkart.review.api.SavedReview;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Puts a shopper's copy of their data together from the part of each service (#166). Identity may call no other
 * service that keeps a shopper's data (Rule 7), so the program does it, and adds no rule about what a part holds.
 *
 * <p>No transaction is open here: each service opens its own.
 */
@Component
class DataExports {

  private static final Logger LOG = LoggerFactory.getLogger(DataExports.class);

  private final DataExportApi identity;
  private final CartDataApi cart;
  private final OrderDataApi orders;
  private final PaymentDataApi payments;
  private final InvoiceApi invoices;
  private final ShippingApi shipping;
  private final ReviewDataApi reviews;
  private final AuditHistoryApi audit;
  private final SuppressionsApi suppressions;
  private final Clock clock;

  DataExports(
      DataExportApi identity,
      CartDataApi cart,
      OrderDataApi orders,
      PaymentDataApi payments,
      InvoiceApi invoices,
      ShippingApi shipping,
      ReviewDataApi reviews,
      AuditHistoryApi audit,
      SuppressionsApi suppressions,
      Clock clock) {
    this.identity = identity;
    this.cart = cart;
    this.orders = orders;
    this.payments = payments;
    this.invoices = invoices;
    this.shipping = shipping;
    this.reviews = reviews;
    this.audit = audit;
    this.suppressions = suppressions;
    this.clock = clock;
  }

  /** Writes the request down first, so that the limit counts it, and answers it once the file is whole. */
  DataExport makeFor(UserId user) {
    UUID request = identity.begin(user);
    DataExport file;
    try {
      AccountData account = identity.accountOf(user, request);
      SavedCart savedCart = cart.cartOf(user);
      List<SavedWish> wishlist = cart.wishlistOf(user);
      List<SavedOrder> placed = orders.ordersOf(user);
      // payment, invoice and shipping know no shopper: they are asked about the shopper's own orders.
      List<OrderId> ids = placed.stream().map(SavedOrder::id).toList();
      List<SavedPayment> paid = payments.paymentsOf(ids);
      List<SavedPaymentMessage> messages = payments.messagesOf(ids);
      List<SavedRefund> refunds = payments.refundsOf(ids);
      List<SavedPayback> paidBack = orders.paybacksOf(user);
      List<IssuedInvoice> issued = invoices.invoicesOf(ids);
      List<IssuedCreditNote> takenBack = invoices.creditNotesOf(ids);
      List<IssuedChallan> sentAgain = invoices.challansOf(ids);
      List<Shipment> parcels = shipping.shipmentsOf(ids);
      List<SavedReview> written = reviews.reviewsOf(user);
      List<PersonalEntry> history = audit.historyOf(user);
      Suppression stop = suppressions.of(account.email());
      file =
          DataExport.of(
              clock.instant(),
              account,
              savedCart,
              wishlist,
              placed,
              paid,
              messages,
              refunds,
              paidBack,
              issued,
              takenBack,
              sentAgain,
              parcels,
              written,
              history,
              stop);
    } catch (RuntimeException failure) {
      // No half file: the shopper gets the error, and the request does not count.
      try {
        identity.fail(user, request);
      } catch (RuntimeException alsoFailed) {
        failure.addSuppressed(alsoFailed);
      }
      throw failure;
    }
    identity.finish(user, request);
    LOG.atInfo()
        .addKeyValue("event", "data_exported")
        .addKeyValue("userId", user.value())
        .log("a copy of a shopper's data was made");
    return file;
  }
}
