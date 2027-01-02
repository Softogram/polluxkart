package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.audit.api.AuditHistoryApi;
import com.polluxkart.cart.api.CartDataApi;
import com.polluxkart.cart.api.SavedCart;
import com.polluxkart.cart.api.SavedWish;
import com.polluxkart.identity.api.AccountData;
import com.polluxkart.identity.api.DataExportApi;
import com.polluxkart.identity.api.Role;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.invoice.api.StoreTaxDetails;
import com.polluxkart.notification.api.Suppression;
import com.polluxkart.notification.api.SuppressionsApi;
import com.polluxkart.order.api.OrderDataApi;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.api.SavedPayback;
import com.polluxkart.payment.api.AttemptStatus;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.review.api.RejectionReason;
import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.api.SavedReview;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CorrectTracking;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** How the program puts a copy together when one of the services fails meanwhile (#166). */
class DataExportsTest {

  private static final UserId PRIYA = new UserId(UUID.fromString("0190a1b2-0000-7000-8000-000000000001"));
  private static final UUID REQUEST = UUID.fromString("0190a1b2-0000-7000-8000-000000000002");
  private static final Instant NOW = Instant.parse("2026-12-22T09:30:00Z");

  /** What identity was asked, in order. */
  private final List<String> asked = new ArrayList<>();

  @Test
  void aWholeFileIsAnsweredAsMade() {
    var exports = exports(cart(user -> null), user -> List.of());

    DataExport file = exports.makeFor(PRIYA);

    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "finish " + REQUEST);
    assertThat(file.madeAt()).isEqualTo(NOW);
    assertThat(file.account().email()).isEqualTo("priya.sharma@example.com");
    assertThat(file).hasToString("[data export]");
  }

  @Test
  void aPartThatFailsGivesNoHalfFileAndTheRequestDoesNotCount() {
    var broken = new IllegalStateException("the cart's database is away");
    var exports =
        exports(
            cart(
                user -> {
                  throw broken;
                }),
            user -> List.of());

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  @Test
  void aWishlistThatFailsGivesNoHalfFileEither() {
    var broken = new IllegalStateException("the wishlist's database is away");
    var exports =
        exports(
            new CartDataApi() {
              @Override
              public SavedCart cartOf(UserId user) {
                return null;
              }

              @Override
              public List<SavedWish> wishlistOf(UserId user) {
                throw broken;
              }
            },
            user -> List.of());

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  @Test
  void ordersThatFailGiveNoHalfFileEither() {
    var broken = new IllegalStateException("the order's database is away");
    var exports =
        exports(
            cart(user -> null),
            orders(user -> {
              throw broken;
            }),
            user -> List.of());

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  @Test
  void theFailureIsWhatTheShopperGetsEvenWhenWritingItDownFailsToo() {
    var broken = new IllegalStateException("the audit's database is away");
    var exports =
        new DataExports(
            new Identity() {
              @Override
              public void fail(UserId user, UUID request) {
                super.fail(user, request);
                throw new IllegalStateException("and identity's too");
              }
            },
            cart(user -> null),
            orders(user -> List.of()),
            payments(orders -> List.of()),
            invoices(orders -> List.of()),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> {
              throw broken;
            },
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    assertThatThrownBy(() -> exports.makeFor(PRIYA))
        .isSameAs(broken)
        .satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  @Test
  void aRefusalAtTheStartAsksNothingElse() {
    var exports =
        new DataExports(
            new Identity() {
              @Override
              public UUID begin(UserId user) {
                asked.add("begin");
                throw new IllegalStateException("too many today");
              }
            },
            cart(
                user -> {
                  throw new AssertionError("cart was asked");
                }),
            orders(user -> {
              throw new AssertionError("order was asked");
            }),
            payments(
                orders -> {
                  throw new AssertionError("payment was asked");
                }),
            invoices(
                orders -> {
                  throw new AssertionError("invoice was asked");
                }),
            shipments(
                orders -> {
                  throw new AssertionError("shipping was asked");
                }),
            user -> {
              throw new AssertionError("review was asked");
            },
            user -> {
              throw new AssertionError("audit was asked");
            },
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).hasMessage("too many today");
    assertThat(asked).containsExactly("begin");
  }

  /** A4 of #138: payment is asked about the shopper's own orders, and an attempt of another order stays out. */
  @Test
  void anAttemptOfAnotherOrderStaysOutAndNamesNobody() {
    var stray =
        new SavedPayment(
            new OrderId(UUID.randomUUID()),
            1,
            new Money(2_999_900),
            "INR",
            AttemptStatus.CREATED,
            "order_StrayAttempt00",
            NOW,
            null,
            null,
            null);
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of(stray)),
            invoices(placed -> List.of()),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.payments()).isEmpty();
    assertThat(file.sharedWith()).extracting(DataExport.ExportedCompany::company).doesNotContain("Razorpay");
  }

  /** E1 of #161: a review that the shop did not publish says why, in the words that the shopper reads on the page. */
  @Test
  void aReviewThatIsNotPublishedSaysWhy() {
    var rejected =
        new SavedReview(
            UUID.randomUUID(),
            "Galaxy A56",
            "Samsung",
            "Black, 128 GB",
            1,
            "Stopped charging",
            "Call me on 98765 43210.",
            "Priya",
            ReviewStatus.REJECTED,
            RejectionReason.ADVERTISING,
            NOW,
            NOW,
            null);
    var waiting =
        new SavedReview(
            UUID.randomUUID(), null, null, "", 4, "Bright", "Bright screen.", "Priya", ReviewStatus.PENDING, null,
            NOW, NOW, null);
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of()),
            invoices(placed -> List.of()),
            shipments(parcels -> List.of()),
            user -> List.of(rejected, waiting),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.reviews())
        .extracting(DataExport.ExportedReview::status)
        .containsExactly("not published: it advertises something, or has a link", "waiting to be checked");
  }

  /** D1 of #140: a message of Razorpay's about another order stays out of the copy. */
  @Test
  void aMessageOfAnotherOrderStaysOut() {
    var stray =
        new SavedPaymentMessage(new OrderId(UUID.randomUUID()), 1, "payment.captured", NOW, "{\"vpa\":\"someone@okaxis\"}");
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of(), placed -> List.of(stray)),
            invoices(placed -> List.of()),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.paymentMessages()).isEmpty();
  }

  /** R11 of #145: a refund of another order stays out of the copy. */
  @Test
  void aRefundOfAnotherOrderStaysOut() {
    var stray =
        new SavedRefund(
            UUID.randomUUID(),
            new OrderId(UUID.randomUUID()),
            UUID.randomUUID(),
            1,
            new Money(10000),
            RefundReason.CANCELLED,
            RefundStatus.REQUESTED,
            NOW,
            null,
            null);
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of(), placed -> List.of(), placed -> List.of(stray)),
            invoices(placed -> List.of()),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.refunds()).isEmpty();
  }

  /** E2 of #155: the invoice of another order, with somebody's name and address, stays out of the copy. */
  @Test
  void anInvoiceOfAnotherOrderStaysOut() {
    var stray =
        new IssuedInvoice(
            new OrderId(UUID.randomUUID()),
            "PK/26-27/000123",
            NOW,
            new IssueInvoice.Buyer(
                "Rahul Verma", "221 Lake View Colony", null, "Bhopal", IndianState.MADHYA_PRADESH, "462013"),
            new Money(2_999_900));
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of()),
            invoices(placed -> List.of(stray)),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.invoices()).isEmpty();
  }

  /** E1 of #149: the parcel of another order, with its tracking number, stays out of the copy. */
  @Test
  void aParcelOfAnotherOrderStaysOut() {
    var stray =
        new Shipment(
            UUID.randomUUID(),
            new OrderId(UUID.randomUUID()),
            new CourierId(UUID.randomUUID()),
            "Swift Couriers",
            "AWB123456",
            "https://courier.example/track/AWB123456",
            NOW,
            null,
            null);
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of()),
            invoices(placed -> List.of()),
            shipments(placed -> List.of(stray)),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    DataExport file = exports.makeFor(PRIYA);

    assertThat(file.shipments()).isEmpty();
  }

  /** E3 of #155 */
  @Test
  void invoicesThatFailGiveNoHalfFileEither() {
    var broken = new IllegalStateException("the invoice's database is away");
    var exports =
        new DataExports(
            new Identity(),
            cart(user -> null),
            orders(user -> List.of()),
            payments(placed -> List.of()),
            invoices(
                placed -> {
                  throw broken;
                }),
            shipments(parcels -> List.of()),
            user -> List.of(),
            user -> List.of(),
            suppressions(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  /** E2 of #157: the credit note of another order stays out of the copy. */
  @Test
  void aCreditNoteOfAnotherOrderStaysOut() {
    var stray =
        new IssuedCreditNote(
            new OrderId(UUID.randomUUID()),
            "CN/26-27/000012",
            NOW,
            "PK/26-27/000123",
            NOW,
            CreditNoteReason.RETURNED,
            new Money(2_999_900));

    DataExport file = exportsWith(invoices(placed -> List.of(), placed -> List.of(stray))).makeFor(PRIYA);

    assertThat(file.creditNotes()).isEmpty();
  }

  /** E3 of #157 */
  @Test
  void creditNotesThatFailGiveNoHalfFileEither() {
    var broken = new IllegalStateException("the invoice's database is away");
    var exports =
        exportsWith(
            invoices(
                placed -> List.of(),
                placed -> {
                  throw broken;
                }));

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  /** X1 of #435: the challan of another order stays out of the copy, and one that fails gives no half file. */
  @Test
  void aChallanOfAnotherOrderStaysOut() {
    var stray =
        new IssuedChallan(
            new OrderId(UUID.randomUUID()), "DC/26-27/000001", NOW, "PK/26-27/000123", NOW, new Money(2_542_288));

    DataExport file =
        exportsWith(invoices(placed -> List.of(), placed -> List.of(), placed -> List.of(stray))).makeFor(PRIYA);

    assertThat(file.deliveryChallans()).isEmpty();
  }

  /** X1 of #435 */
  @Test
  void challansThatFailGiveNoHalfFileEither() {
    var broken = new IllegalStateException("the invoice's database is away");
    var exports =
        exportsWith(
            invoices(
                placed -> List.of(),
                placed -> List.of(),
                placed -> {
                  throw broken;
                }));

    assertThatThrownBy(() -> exports.makeFor(PRIYA)).isSameAs(broken);
    assertThat(asked).containsExactly("begin", "accountOf " + REQUEST, "fail " + REQUEST);
  }

  // Helpers.

  /** Of a shopper without an order, by an invoice service of the test's own. */
  private DataExports exportsWith(InvoiceApi invoices) {
    return new DataExports(
        new Identity(),
        cart(user -> null),
        orders(user -> List.of()),
        payments(placed -> List.of()),
        invoices,
        shipments(parcels -> List.of()),
        user -> List.of(),
        user -> List.of(),
        suppressions(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  /** Invoice with these invoices, none of which was taken back. */
  private static InvoiceApi invoices(Function<List<OrderId>, List<IssuedInvoice>> invoicesOf) {
    return invoices(invoicesOf, orders -> List.of());
  }

  private static InvoiceApi invoices(
      Function<List<OrderId>, List<IssuedInvoice>> invoicesOf,
      Function<List<OrderId>, List<IssuedCreditNote>> creditNotesOf) {
    return invoices(invoicesOf, creditNotesOf, orders -> List.of());
  }

  private static InvoiceApi invoices(
      Function<List<OrderId>, List<IssuedInvoice>> invoicesOf,
      Function<List<OrderId>, List<IssuedCreditNote>> creditNotesOf,
      Function<List<OrderId>, List<IssuedChallan>> challansOf) {
    return new InvoiceApi() {
      @Override
      public StoreTaxDetails taxDetails() {
        throw new AssertionError("a shopper's copy says nothing about the seller");
      }

      @Override
      public IssuedInvoice issue(IssueInvoice invoice) {
        throw new AssertionError("nothing is issued");
      }

      @Override
      public void requireIssuable(OrderId order, IndianState shop) {
        throw new AssertionError("nothing is issued");
      }

      @Override
      public List<IssuedInvoice> invoicesOf(List<OrderId> orders) {
        return invoicesOf.apply(orders);
      }

      @Override
      public List<IssuedInvoice> invoicesAfter(@Nullable String after, int most) {
        throw new AssertionError("a shopper's copy has only the invoices of their own orders");
      }

      @Override
      public InvoicePdf pdfOf(OrderId order) {
        throw new AssertionError("the export holds no PDF");
      }

      @Override
      public IssuedCreditNote issueCreditNote(OrderId order, CreditNoteReason reason) {
        throw new AssertionError("nothing is issued");
      }

      @Override
      public List<IssuedCreditNote> creditNotesOf(List<OrderId> orders) {
        return creditNotesOf.apply(orders);
      }

      @Override
      public InvoicePdf creditNotePdfOf(OrderId order) {
        throw new AssertionError("the export holds no PDF");
      }

      @Override
      public IssuedChallan issueChallan(OrderId order) {
        throw new AssertionError("nothing is issued");
      }

      @Override
      public List<IssuedChallan> challansOf(List<OrderId> orders) {
        return challansOf.apply(orders);
      }

      @Override
      public void requireChallanIssuable(OrderId order) {
        throw new AssertionError("nothing is issued");
      }

      @Override
      public InvoicePdf challanPdfOf(OrderId order) {
        throw new AssertionError("the export holds no PDF");
      }
    };
  }

  /** Shipping with these parcels, which records none. */
  private static ShippingApi shipments(Function<List<OrderId>, List<Shipment>> shipmentsOf) {
    return new ShippingApi() {
      @Override
      public Parcel checkParcel(CourierId courier, String trackingNumber) {
        throw new AssertionError("nothing is shipped");
      }

      @Override
      public Shipment record(RecordShipment shipment) {
        throw new AssertionError("nothing is shipped");
      }

      @Override
      public Shipment markDelivered(OrderId order, UUID key, Instant at) {
        throw new AssertionError("nothing is delivered");
      }

      @Override
      public Shipment markSentBack(OrderId order, Instant at) {
        throw new AssertionError("nothing comes back");
      }

      @Override
      public String tidyTrackingNumber(String typed) {
        throw new AssertionError("nothing is corrected");
      }

      @Override
      public Shipment correctTrackingNumber(CorrectTracking correction) {
        throw new AssertionError("nothing is corrected");
      }

      @Override
      public List<Shipment> shipmentsOf(List<OrderId> orders) {
        return shipmentsOf.apply(orders);
      }
    };
  }

  /** Payment with these attempts, and no message of Razorpay's. */
  private static PaymentDataApi payments(Function<List<OrderId>, List<SavedPayment>> attempts) {
    return payments(attempts, orders -> List.of());
  }

  private static PaymentDataApi payments(
      Function<List<OrderId>, List<SavedPayment>> attempts,
      Function<List<OrderId>, List<SavedPaymentMessage>> messages) {
    return payments(attempts, messages, orders -> List.of());
  }

  private static PaymentDataApi payments(
      Function<List<OrderId>, List<SavedPayment>> attempts,
      Function<List<OrderId>, List<SavedPaymentMessage>> messages,
      Function<List<OrderId>, List<SavedRefund>> refunds) {
    return new PaymentDataApi() {
      @Override
      public List<SavedPayment> paymentsOf(List<OrderId> orders) {
        return attempts.apply(orders);
      }

      @Override
      public List<SavedPaymentMessage> messagesOf(List<OrderId> orders) {
        return messages.apply(orders);
      }

      @Override
      public List<SavedRefund> refundsOf(List<OrderId> orders) {
        return refunds.apply(orders);
      }
    };
  }

  /** The orders of a shopper, by a function of the test's own, and no payback of cash (#402). */
  private static OrderDataApi orders(Function<UserId, List<SavedOrder>> placed) {
    return new OrderDataApi() {
      @Override
      public List<SavedOrder> ordersOf(UserId account) {
        return placed.apply(account);
      }

      @Override
      public List<SavedPayback> paybacksOf(UserId account) {
        return List.of();
      }
    };
  }

  private DataExports exports(CartDataApi cart, AuditHistoryApi audit) {
    return exports(cart, orders(user -> List.of()), audit);
  }

  private DataExports exports(CartDataApi cart, OrderDataApi orders, AuditHistoryApi audit) {
    return new DataExports(
        new Identity(),
        cart,
        orders,
        payments(placed -> List.of()),
        invoices(placed -> List.of()),
        shipments(parcels -> List.of()),
        user -> List.of(),
        audit,
        suppressions(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  /** A cart whose wishlist is empty. */
  private static CartDataApi cart(Function<UserId, SavedCart> cartOf) {
    return new CartDataApi() {
      @Override
      public SavedCart cartOf(UserId user) {
        return cartOf.apply(user);
      }

      @Override
      public List<SavedWish> wishlistOf(UserId user) {
        return List.of();
      }
    };
  }

  private static SuppressionsApi suppressions() {
    return new SuppressionsApi() {
      @Override
      public boolean lift(EmailAddress address) {
        throw new AssertionError("nothing is lifted");
      }

      @Override
      public Suppression of(EmailAddress address) {
        return null;
      }
    };
  }

  /** Identity, which writes down what it was asked. */
  private class Identity implements DataExportApi {

    @Override
    public UUID begin(UserId user) {
      asked.add("begin");
      return REQUEST;
    }

    @Override
    public AccountData accountOf(UserId user, UUID answering) {
      asked.add("accountOf " + answering);
      return new AccountData(
          user,
          new EmailAddress("priya.sharma@example.com"),
          "Priya Sharma",
          Role.CUSTOMER,
          true,
          NOW.minusSeconds(3600),
          true,
          false,
          null,
          List.of(),
          List.of(),
          List.of(),
          List.of(),
          List.of());
    }

    @Override
    public void finish(UserId user, UUID request) {
      asked.add("finish " + request);
    }

    @Override
    public void fail(UserId user, UUID request) {
      asked.add("fail " + request);
    }
  }
}
