package com.polluxkart.order.internal.web;

import com.polluxkart.cart.api.PutLine;
import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.invoice.api.InvoicePdf;
import com.polluxkart.order.internal.BoughtAgain;
import com.polluxkart.order.internal.BuyingAgain;
import com.polluxkart.order.internal.Cancellations;
import com.polluxkart.order.internal.ListedOrder;
import com.polluxkart.order.internal.Moved;
import com.polluxkart.order.internal.OrderInvoices;
import com.polluxkart.order.internal.OrderPayments;
import com.polluxkart.order.internal.OrderShipments;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PayNow;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.order.internal.PlaceOrder;
import com.polluxkart.order.internal.PlacedOrder;
import com.polluxkart.order.internal.Placements;
import com.polluxkart.order.internal.ReturnWindows;
import com.polluxkart.order.internal.ShopperOrders;
import com.polluxkart.order.internal.ShownOrder;
import com.polluxkart.order.internal.Supply;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.Shipment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Orders of a shopper who is signed in. Placing one needs an {@code Idempotency-Key}, a new UUID for each attempt
 * that the page makes, so that a double click or a lost answer places it once and gets the same answer.
 */
@RestController
class OrderController {

  private final Placements placements;
  private final ShopperOrders orders;
  private final OrderPayments payments;
  private final BuyingAgain buyingAgain;
  private final Cancellations cancellations;
  private final OrderShipments shipments;
  private final OrderInvoices invoices;
  private final ReturnWindows returns;

  OrderController(
      Placements placements,
      ShopperOrders orders,
      OrderPayments payments,
      BuyingAgain buyingAgain,
      Cancellations cancellations,
      OrderShipments shipments,
      OrderInvoices invoices,
      ReturnWindows returns) {
    this.placements = placements;
    this.orders = orders;
    this.payments = payments;
    this.buyingAgain = buyingAgain;
    this.cancellations = cancellations;
    this.shipments = shipments;
    this.invoices = invoices;
    this.returns = returns;
  }

  /**
   * The shopper's own orders, one page at a time, the newest first. Between two orders of one moment the larger id
   * comes first, so every order stands on exactly one page. A page behind the last one has no items.
   *
   * @param page counts from 1
   * @param size how many orders a page holds
   */
  @GetMapping("/api/v1/orders")
  ListView listOwnOrders(
      @AuthenticationPrincipal UserId shopper,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
    ListedOrder.Page found = orders.list(shopper, page, size);
    return new ListView(
        found.items().stream().map(ListedView::of).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  /**
   * One order of the shopper, as it was placed, and where it stands, and whether "Pay now" would start a payment of
   * it. Another shopper's order answers 404 {@code order_not_found}, exactly as a number that no order has.
   */
  @GetMapping("/api/v1/orders/{number}")
  ShownView readOwnOrder(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    ShownOrder order = orders.one(shopper, number);
    String invoice = invoices.numberFor(order.id());
    return ShownView.of(
        order,
        payments.canPay(order),
        invoice,
        // Only an invoice can be taken back, or sent again with a replacement (#435).
        invoice == null ? null : invoices.creditNoteFor(order.id()),
        invoice == null ? null : invoices.challanFor(order.id()),
        shipments.of(order.id()),
        returns.lastDayOpenNow(order));
  }

  /**
   * The GST invoice of the shopper's own order, as a PDF to download (#156). Another shopper's order answers 404
   * {@code order_not_found}, exactly as a number that no order has, and an order that was not shipped 404 {@code
   * invoice_not_found}. No answer of the API may be kept by a browser or anything on the way, and this one is somebody's
   * name and address.
   */
  @GetMapping(path = "/api/v1/orders/{number}/invoice", produces = MediaType.APPLICATION_PDF_VALUE)
  ResponseEntity<byte[]> downloadOwnInvoice(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    return download(invoices.pdf(shopper, number));
  }

  /**
   * The credit note that took the invoice of the shopper's own order back, as a PDF to download (#388). Everything is
   * as for the invoice, and an order that has no credit note answers 404 {@code credit_note_not_found}.
   */
  @GetMapping(path = "/api/v1/orders/{number}/credit-note", produces = MediaType.APPLICATION_PDF_VALUE)
  ResponseEntity<byte[]> downloadOwnCreditNote(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    return download(invoices.creditNotePdf(shopper, number));
  }

  /**
   * The delivery challan that went with the replacement of the shopper's own order, as a PDF to download (#435).
   * Everything is as for the invoice, and an order that has no challan answers 404 {@code challan_not_found}.
   */
  @GetMapping(path = "/api/v1/orders/{number}/delivery-challan", produces = MediaType.APPLICATION_PDF_VALUE)
  ResponseEntity<byte[]> downloadOwnChallan(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    return download(invoices.challanPdf(shopper, number));
  }

  private static ResponseEntity<byte[]> download(InvoicePdf file) {
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.fileName()).build().toString())
        .body(Base64.getDecoder().decode(file.base64()));
  }

  /**
   * Places the order of the shopper's cart, to one of their own addresses, at exactly the total that they saw. The
   * stock is held before the order is saved. Every repeat of the attempt answers with the same order.
   */
  @PostMapping("/api/v1/orders")
  @ResponseStatus(HttpStatus.CREATED)
  PlacedView placeOrder(
      @AuthenticationPrincipal UserId shopper,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody Asked asked) {
    return PlacedView.of(
        placements.place(
            shopper,
            idempotencyKey,
            new PlaceOrder(
                asked.addressId(),
                asked.paymentMethod(),
                new Money(asked.expectedTotalPaise()),
                asked.couponCode())));
  }

  /**
   * Starts a payment of the shopper's own order, which waits for its payment: a Razorpay order for exactly the order's
   * total, which Razorpay's window then takes. It reads no body, so no amount from the page counts. The same key again
   * answers with the same payment; a new key starts the order's next attempt.
   *
   * <p>Another shopper's order answers 404 {@code order_not_found}, exactly as a number that no order has, and an
   * order that does not wait for its payment 409 {@code order_not_awaiting_payment}. Neither starts anything. When
   * Razorpay does not create its order, 503 {@code payment_unavailable}: nothing was charged, and a new key tries again.
   */
  @PostMapping("/api/v1/orders/{number}/payments")
  @ResponseStatus(HttpStatus.CREATED)
  PaymentView startPayment(
      @AuthenticationPrincipal UserId shopper,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey) {
    return PaymentView.of(payments.start(shopper, number, idempotencyKey));
  }

  /**
   * "Buy again" (#356): the lines of the shopper's own order that are still on sale go into their cart, each in its
   * old quantity, at today's prices, and the answer says for every line what became of it. A line that the cart holds
   * already keeps the larger quantity, so a second press changes nothing. It reads no body.
   *
   * <p>Another shopper's order answers 404 {@code order_not_found}, exactly as a number that no order has, and no cart
   * is touched.
   */
  @PostMapping("/api/v1/orders/{number}/buy-again")
  BoughtAgainView buyOrderAgain(@AuthenticationPrincipal UserId shopper, @PathVariable String number) {
    return BoughtAgainView.of(buyingAgain.buyAgain(shopper, number));
  }

  /**
   * The shopper cancels their own order before it is packed (#137). The body names the status that their page showed,
   * and the cancel succeeds only while the order is still there. Its stock goes back, every payment of it that Razorpay
   * took is refunded in full, and the shopper gets an email, each once, after the cancel is saved. The same key again
   * answers with the same cancel, also after the order moved on.
   *
   * <p>A status that a shopper may not cancel from, such as PACKED, answers 409 {@code illegal_transition}, and an
   * order that somebody moved since 409 {@code order_status_changed}. Another shopper's order answers 404 {@code
   * order_not_found}, exactly as a number that no order has. While a payment of the waiting order is with Razorpay,
   * 409 {@code payment_being_checked}. Nothing changes then.
   */
  @PostMapping("/api/v1/orders/{number}/cancellation")
  CancelledView cancelOrder(
      @AuthenticationPrincipal UserId shopper,
      @PathVariable String number,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody CancelAsked asked) {
    Moved moved = cancellations.cancel(shopper, number, asked.from(), idempotencyKey);
    return new CancelledView(number, moved.at());
  }

  /**
   * What the shopper asks to cancel.
   *
   * @param from the status that the order's page showed: PENDING_PAYMENT or CONFIRMED
   */
  record CancelAsked(@NotNull OrderStatus from) {}

  /**
   * A cancel, as it was made the first time.
   *
   * @param cancelledAt when the order was cancelled
   */
  record CancelledView(String number, Instant cancelledAt) {}

  /**
   * What "Buy again" did. It holds no price: the cart's own answer has today's.
   *
   * @param lines every line of the order, in the order of the order
   * @param inCart how many of them the cart holds now
   * @param leftOut how many could not go in
   */
  record BoughtAgainView(List<BoughtLineView> lines, int inCart, int leftOut) {

    static BoughtAgainView of(BoughtAgain bought) {
      return new BoughtAgainView(
          bought.lines().stream().map(BoughtLineView::of).toList(), bought.inCart(), bought.leftOut());
    }
  }

  /**
   * One line of the order, named as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param quantity as many as the order held
   * @param outcome PUT_IN when it went in or its quantity was raised to the order's, ALREADY_IN_CART when the cart
   *     held as many already, NOT_ON_SALE, OUT_OF_STOCK, or CART_FULL when the cart holds 50 different versions
   * @param fewerInStock whether the cart now holds more of it than can be bought just now
   */
  record BoughtLineView(
      String name, String brand, String choices, int quantity, PutLine.Outcome outcome, boolean fewerInStock) {

    static BoughtLineView of(BoughtAgain.Line line) {
      return new BoughtLineView(
          line.name(), line.brand(), line.choices(), line.quantity(), line.outcome(), line.fewerInStock());
    }
  }

  /**
   * Checks what Razorpay's window reported after the shopper paid, and confirms the order once the money is taken. The
   * page may send the same report again, also at the same moment: it needs no {@code Idempotency-Key}, because the
   * payment's own id makes a repeat harmless, and the answer may change from WAITING to PAID.
   *
   * <p>Another shopper's order answers 404 {@code order_not_found}, exactly as a number that no order has. A report
   * that Razorpay did not sign for this order answers 400 {@code payment_not_verified}, a payment of another amount 409
   * {@code payment_being_checked}, and when Razorpay does not answer 503 {@code payment_check_unavailable}. None of
   * them confirms the order.
   */
  @PostMapping("/api/v1/orders/{number}/payments/verify")
  CheckedView verifyPayment(
      @AuthenticationPrincipal UserId shopper, @PathVariable String number, @Valid @RequestBody Report report) {
    return new CheckedView(
        payments.verify(shopper, number, report.razorpayPaymentId(), report.razorpaySignature()));
  }

  /**
   * What Razorpay's window reported. The window names a Razorpay order too, which is not read: the shop checks
   * against the one that it stored.
   *
   * @param razorpayPaymentId such as pay_IH4NVgf4Dreq1l
   * @param razorpaySignature 64 hexadecimal digits
   */
  record Report(
      @NotNull @Pattern(regexp = "pay_[A-Za-z0-9]{14}") String razorpayPaymentId,
      @NotNull @Pattern(regexp = "[0-9a-f]{64}") String razorpaySignature) {}

  /**
   * @param state PAID once the order is confirmed. WAITING while Razorpay has not taken the money yet: ask again
   */
  record CheckedView(OrderPayments.Checked state) {}

  /**
   * What Razorpay's window needs to take the payment, and nothing more.
   *
   * @param attempt counts the order's attempts to pay from 1
   * @param keyId the shop's public key at Razorpay. Never the secret
   * @param razorpayOrderId Razorpay's order, such as order_Qs9vE2kXb1T0aZ
   * @param amountPaise what Razorpay's order holds: the order's total
   * @param currency always INR
   * @param payBefore when Razorpay's window closes itself, a few minutes before the order's stock is given back
   * @param secondsLeft from this answer until payBefore, for the window's own clock
   */
  record PaymentView(
      int attempt,
      String keyId,
      String razorpayOrderId,
      long amountPaise,
      String currency,
      Instant payBefore,
      long secondsLeft) {

    static PaymentView of(OrderPayments.Started started) {
      return new PaymentView(
          started.attempt(),
          started.keyId(),
          started.razorpayOrderId(),
          started.amount().paise(),
          started.currency(),
          started.payBefore(),
          started.secondsLeft());
    }
  }

  /**
   * @param addressId one of the shopper's own saved addresses, as for the quote
   * @param paymentMethod as for the quote
   * @param expectedTotalPaise the total of the quote that the page showed. Another total is refused with {@code
   *     price_changed}
   * @param couponCode the code of the quote, as the shopper typed it. Null or empty for none
   */
  record Asked(
      @NotNull UUID addressId,
      @NotNull PaymentMethod paymentMethod,
      @NotNull @PositiveOrZero Long expectedTotalPaise,
      @Nullable @Size(max = 40) String couponCode) {}

  /**
   * Every amount is in paise, GST included, as the order saved it, and is never worked out again elsewhere.
   *
   * @param number such as PK2612-00042
   * @param status where the goods are: PENDING_PAYMENT while an order paid online waits for its payment, CONFIRMED
   *     once it is paid or when it is paid in cash
   * @param paymentStatus where the money is: AWAITING while a payment online is not through, COD_PENDING while the
   *     cash of a cash order is not collected
   * @param lines in the order of the cart
   * @param units how many things the lines hold together
   * @param goodsPaise the lines before any discount
   * @param discountPaise what a coupon took off. 0 for none
   * @param deliveryFeePaise 0 when delivery is free
   * @param cashFeePaise what paying in cash added. 0 for none, and for an order paid online
   * @param totalPaise what the shopper pays: the goods less the discount, the delivery fee and the fee for cash
   * @param supply whether the GST is CGST and SGST, or IGST
   * @param fewestDays from the order to the door, as the checkout promised
   * @param mostDays never fewer than fewestDays
   * @param history every move of the order, the oldest first, beginning with the status that it was placed in
   * @param payNow whether "Pay now" would start a payment, and if not, why: YES, NOT_WAITING, BEING_CHECKED, TOO_LATE
   *     or ATTEMPTS_USED_UP (#141)
   * @param payBefore when the time to pay ends, 25 minutes after the order was placed, while it waits for an online
   *     payment. Null otherwise
   * @param cancellable whether the shopper may cancel it now (#137): until it is packed, and not while a payment of it
   *     is being checked
   * @param invoiceNumber such as PK/26-27/000123, once the order has its GST invoice, which {@code
   *     /api/v1/orders/{number}/invoice} downloads (#156). Null before it was shipped
   * @param creditNoteNumber such as CN/26-27/000012, once a credit note took that invoice back, which {@code
   *     /api/v1/orders/{number}/credit-note} downloads (#388). Null while the invoice stands
   * @param challanNumber such as DC/26-27/000001, the delivery challan that sent the goods of that invoice again with
   *     its replacement, which {@code /api/v1/orders/{number}/delivery-challan} downloads (#435). Null before
   * @param shipment its parcel, once it left the shop (#149). Null before
   * @param replacementShipment the parcel of its replacement, once that left (#435). Null before, and for an order with
   *     no replacement
   * @param returnLastDay the last day on which the shopper may ask to return their delivered order, such as 2027-01-09
   *     (#151), while they still may. Null at any other status and after it
   */
  record ShownView(
      String number,
      Instant placedAt,
      OrderStatus status,
      PaymentMethod paymentMethod,
      PaymentStatus paymentStatus,
      List<LineView> lines,
      int units,
      long goodsPaise,
      long discountPaise,
      long deliveryFeePaise,
      long cashFeePaise,
      long totalPaise,
      Supply supply,
      long cgstPaise,
      long sgstPaise,
      long igstPaise,
      DeliverToView deliverTo,
      int fewestDays,
      int mostDays,
      List<StepView> history,
      PayNow payNow,
      @Nullable Instant payBefore,
      boolean cancellable,
      @Nullable String invoiceNumber,
      @Nullable String creditNoteNumber,
      @Nullable String challanNumber,
      @Nullable ShipmentView shipment,
      @Nullable ShipmentView replacementShipment,
      @Nullable LocalDate returnLastDay) {

    static ShownView of(
        ShownOrder order,
        OrderPayments.CanPay canPay,
        @Nullable String invoiceNumber,
        @Nullable String creditNoteNumber,
        @Nullable String challanNumber,
        OrderShipments.OfTheOrder parcels,
        @Nullable LocalDate returnLastDay) {
      Shipment shipment = parcels.sale();
      Shipment replacement = parcels.replacement();
      var to = order.deliverTo();
      return new ShownView(
          order.number(),
          order.placedAt(),
          order.status(),
          order.paymentMethod(),
          order.paymentStatus(),
          order.lines().stream().map(LineView::of).toList(),
          order.units(),
          order.goods().paise(),
          order.discount().paise(),
          order.deliveryFee().paise(),
          order.cashFee().paise(),
          order.total().paise(),
          order.supply(),
          order.cgst().paise(),
          order.sgst().paise(),
          order.igst().paise(),
          new DeliverToView(
              to.name(),
              to.phone(),
              to.line1(),
              to.line2(),
              to.landmark(),
              to.city(),
              to.state(),
              to.pincode(),
              to.district()),
          order.fewestDays(),
          order.mostDays(),
          order.history().stream().map(StepView::of).toList(),
          canPay.payNow(),
          canPay.payBefore(),
          Cancellations.mayCancel(order.status(), canPay.payNow()),
          invoiceNumber,
          creditNoteNumber,
          challanNumber,
          shipment == null ? null : ShipmentView.of(shipment),
          replacement == null ? null : ShipmentView.of(replacement),
          returnLastDay);
    }
  }

  /**
   * The parcel of an order that left the shop (#149).
   *
   * @param courier the courier's name
   * @param trackingNumber the number that the courier gave the parcel
   * @param trackingLink the courier's page of the parcel, made from its tracking page as it is now. Null for a courier
   *     without one: then the name and the number are all there is
   * @param shippedAt when the shop recorded that it left
   */
  record ShipmentView(String courier, String trackingNumber, @Nullable String trackingLink, Instant shippedAt) {

    static ShipmentView of(Shipment shipment) {
      return new ShipmentView(
          shipment.courier(), shipment.trackingNumber(), shipment.trackingLink(), shipment.recordedAt());
    }
  }

  /**
   * One move of an order. It names nobody and holds no note.
   *
   * @param from null for the first, the status that the order was placed in
   * @param to the status that the order took
   * @param at when it happened: for a delivery, when the shop recorded it
   * @param deliveredOn the day of India on which the courier delivered the parcel, such as 2027-01-02, for a delivery
   *     (#455). Null for every other move
   */
  record StepView(@Nullable OrderStatus from, OrderStatus to, Instant at, @Nullable LocalDate deliveredOn) {

    static StepView of(ShownOrder.Step step) {
      return new StepView(step.from(), step.to(), step.at(), step.deliveredOn());
    }
  }

  /**
   * @param page counts from 1, as asked
   * @param totalItems how many orders the shopper has in all
   * @param totalPages 0 for a shopper without an order
   */
  record ListView(List<ListedView> items, int page, int size, long totalItems, int totalPages) {}

  /**
   * One order in the list, as it was saved.
   *
   * @param number such as PK2612-00042, which leads to the order's page
   * @param units how many things the lines hold together
   * @param totalPaise what the shopper pays, GST included
   * @param lines how many lines the order has
   * @param first the first line, in the order of the cart
   */
  record ListedView(
      String number, Instant placedAt, OrderStatus status, int units, long totalPaise, int lines, FirstView first) {

    static ListedView of(ListedOrder order) {
      var first = order.first();
      return new ListedView(
          order.number(),
          order.placedAt(),
          order.status(),
          order.units(),
          order.total().paise(),
          order.lines(),
          new FirstView(first.name(), first.brand(), first.choices(), PictureView.of(first.picture())));
    }
  }

  /**
   * The first line of an order, as it was sold. Its product may have changed or gone since.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the one that the checkout showed. Null for none
   */
  record FirstView(String name, String brand, String choices, @Nullable PictureView picture) {}

  /**
   * One line as it was sold. Its product may have changed or gone since.
   *
   * @param name of its product
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the one that the checkout showed. Null for none
   * @param unitPricePaise what one cost
   * @param amountPaise the price times the quantity
   */
  record LineView(
      String name,
      String brand,
      String choices,
      @Nullable PictureView picture,
      int quantity,
      long unitPricePaise,
      long amountPaise) {

    static LineView of(ShownOrder.Line line) {
      return new LineView(
          line.name(),
          line.brand(),
          line.choices(),
          PictureView.of(line.picture()),
          line.quantity(),
          line.unitPrice().paise(),
          line.amount().paise());
    }
  }

  /**
   * Where the parcel goes, as it was when the order was placed.
   *
   * @param name of whoever takes the parcel
   * @param phone ten digits
   * @param district where the directory puts the pincode, such as "Lucknow"
   */
  record DeliverToView(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      IndianState state,
      String pincode,
      String district) {}

  /**
   * @param files the same picture in several sizes, the smallest first
   * @param alt what is to be seen on it
   */
  record PictureView(List<PictureFileView> files, String alt) {

    static @Nullable PictureView of(@Nullable CatalogPicture picture) {
      return picture == null
          ? null
          : new PictureView(
              picture.files().stream()
                  .map(file -> new PictureFileView(file.address(), file.width(), file.height()))
                  .toList(),
              picture.alt());
    }
  }

  /**
   * @param address where a browser finds it. What is there never changes
   * @param width in pixels, as height
   */
  record PictureFileView(String address, int width, int height) {}

  /**
   * @param number such as PK2612-00042, which the shopper and the shop call the order by
   * @param status PENDING_PAYMENT for an order paid online, CONFIRMED for cash on delivery
   * @param totalPaise what the shopper pays, GST included
   */
  record PlacedView(
      String number, OrderStatus status, PaymentMethod paymentMethod, long totalPaise, Instant placedAt) {

    static PlacedView of(PlacedOrder order) {
      return new PlacedView(
          order.number(), order.status(), order.paymentMethod(), order.total().paise(), order.placedAt());
    }
  }
}
