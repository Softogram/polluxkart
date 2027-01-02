package com.polluxkart;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.PersonalEntry;
import com.polluxkart.cart.api.SavedCart;
import com.polluxkart.cart.api.SavedWish;
import com.polluxkart.identity.api.AccountData;
import com.polluxkart.identity.api.ConsentPurpose;
import com.polluxkart.identity.api.DataRequestStatus;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.api.Role;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.notification.api.Suppression;
import com.polluxkart.notification.api.SuppressionReason;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.api.SavedPayback;
import com.polluxkart.payment.api.SavedPayment;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.payment.api.SavedRefund;
import com.polluxkart.review.api.RejectionReason;
import com.polluxkart.review.api.SavedReview;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shipping.api.Shipment;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A shopper's copy of the personal data that the shop keeps about them (#166), with names in plain words. Each
 * service gives its own part, and this only puts the parts together and adds the fixed sentences. It is made
 * while the shopper waits and never kept.
 *
 * @param about what this file is
 * @param cart null when the account has no cart
 * @param wishlist the newest first
 * @param orders the newest first
 * @param payments every attempt to pay one of the orders, the oldest first
 * @param paymentMessages Razorpay's messages about those attempts, the oldest first
 * @param refunds every refund of those attempts' money, the oldest first
 * @param cashPaybacks the cash of each returned order in cash that the shop paid back, the newest first (#402)
 * @param invoices the GST invoice of each order that was shipped, the oldest first
 * @param creditNotes the credit note of each of those invoices that was taken back, the oldest first
 * @param deliveryChallans the delivery challan of each of those invoices whose goods were sent again as a replacement,
 *     the oldest first (#435)
 * @param shipments the parcel of each order that left the shop, and of each replacement, the oldest first (#149, #435)
 * @param reviews the newest first (#160)
 * @param history the newest first
 * @param emailsStopped null when the shop's emails go to the address
 * @param sharedWith the companies that handle this data for the shop
 * @param leftOut what the shop keeps and does not put into the file, and why
 * @param explained what each part is, and why the shop keeps it
 */
record DataExport(
    String about,
    Instant madeAt,
    ExportedAccount account,
    List<ExportedAddress> addresses,
    List<ExportedDevice> devicesSignedIn,
    List<ExportedLink> linksForANewPassword,
    List<ExportedAgreement> agreements,
    List<ExportedCopy> earlierCopies,
    @Nullable ExportedCart cart,
    List<ExportedWish> wishlist,
    List<ExportedOrder> orders,
    List<ExportedPayment> payments,
    List<ExportedPaymentMessage> paymentMessages,
    List<ExportedRefund> refunds,
    List<ExportedPayback> cashPaybacks,
    List<ExportedInvoice> invoices,
    List<ExportedCreditNote> creditNotes,
    List<ExportedChallan> deliveryChallans,
    List<ExportedShipment> shipments,
    List<ExportedReview> reviews,
    List<ExportedEntry> history,
    @Nullable ExportedStop emailsStopped,
    List<ExportedCompany> sharedWith,
    List<ExportedGap> leftOut,
    List<ExportedPart> explained) {

  static final String ABOUT =
      "A copy of the personal data that "
          + OurShop.NAME
          + " keeps about you, made when you asked for it on your account page."
          + " The part \"explained\" at the end says what each part is.";

  /**
   * @param accountNumber what the shop's records and logs call the account by
   * @param kind "shopper", or "admin" for somebody who looks after the shop
   * @param open false when an admin closed the account
   * @param appForCodesSince since when an admin's app shows the codes, or null
   */
  record ExportedAccount(
      String accountNumber,
      String email,
      @Nullable String name,
      String kind,
      boolean open,
      Instant joinedAt,
      boolean signsInWithPassword,
      boolean signsInWithGoogle,
      @Nullable Instant appForCodesSince) {}

  /**
   * @param isDefault where orders go unless you choose another
   * @param name of whoever takes the parcel
   * @param state as the shop's records name it, such as UTTAR_PRADESH
   */
  record ExportedAddress(
      boolean isDefault,
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      String state,
      String pincode,
      Instant savedAt) {}

  /** @param browser such as "Chrome on Android", or null when it did not say */
  record ExportedDevice(@Nullable String browser, Instant signedInAt, Instant lastUsedAt) {}

  record ExportedLink(Instant worksUntil) {}

  /**
   * @param to what you agreed to
   * @param version which wording of the texts it was
   * @param until when you stopped it, or null while it holds
   */
  record ExportedAgreement(String to, String version, Instant from, @Nullable Instant until) {}

  /**
   * @param answeredAt null when it was never finished
   * @param outcome "made", "failed", or "not finished"
   */
  record ExportedCopy(Instant askedAt, @Nullable Instant answeredAt, String outcome) {}

  /** @param lines the newest first */
  record ExportedCart(Instant startedAt, Instant lastChangedAt, List<ExportedCartLine> lines) {}

  /**
   * @param versionNumber what the shop calls the version by
   * @param product null when the shop no longer knows the version
   */
  record ExportedCartLine(
      String versionNumber,
      @Nullable String product,
      @Nullable String brand,
      @Nullable String choices,
      int quantity,
      Instant addedAt) {}

  /**
   * @param productNumber what the shop calls the product by
   * @param product its name, such as "Galaxy A56"
   */
  record ExportedWish(String productNumber, String product, String brand, Instant savedAt) {}

  /**
   * @param number such as PK2612-00042, which the shop calls the order by
   * @param status where it is, such as CONFIRMED
   * @param payment "online" or "cash on delivery"
   * @param total such as "29999.00 rupees", GST included
   * @param coupon the code that you used on it, or null
   * @param discount what the coupon took off, such as "500.00 rupees". Null without a coupon
   * @param deliverTo the address as it was when you placed the order
   */
  record ExportedOrder(
      String number,
      Instant placedAt,
      String status,
      String payment,
      String total,
      @Nullable String coupon,
      @Nullable String discount,
      ExportedOrderAddress deliverTo,
      List<ExportedOrderLine> lines,
      List<ExportedStep> history) {}

  /** @param state as the shop's records name it, such as UTTAR_PRADESH */
  record ExportedOrderAddress(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      String state,
      String pincode) {}

  /** @param priceOfOne such as "29999.00 rupees", GST included */
  record ExportedOrderLine(String product, String brand, String choices, int quantity, String priceOfOne) {}

  /**
   * One attempt to pay an order online. The shop never sees what you type into Razorpay's window.
   *
   * @param order the number of the order
   * @param attempt counts the attempts of the order from 1
   * @param amount such as "29999.00 rupees"
   * @param status CREATING while Razorpay is asked, CREATED once its window can take the payment, NOT_CREATED when
   *     Razorpay could not be asked, AUTHORIZED once you paid, CAPTURED once the money is taken, MISMATCHED when
   *     Razorpay named something else than the shop asked for
   * @param atRazorpay what Razorpay calls it, such as order_Qs9vE2kXb1T0aZ. Null until Razorpay created it
   * @param paymentAtRazorpay what Razorpay calls your payment, such as pay_IH4NVgf4Dreq1l. Null until you paid
   * @param takenAt when the shop learned that the money is taken. Null until then
   */
  record ExportedPayment(
      String order,
      int attempt,
      String amount,
      String status,
      Instant startedAt,
      @Nullable String atRazorpay,
      @Nullable String paymentAtRazorpay,
      @Nullable Instant takenAt) {}

  /**
   * One of Razorpay's messages to the shop about a payment of yours (#140).
   *
   * @param order the number of the order
   * @param attempt which attempt to pay it, counted from 1
   * @param event what happened, in Razorpay's words, such as payment.captured
   * @param asSent the message, exactly as Razorpay sent it
   */
  record ExportedPaymentMessage(
      String order, int attempt, @Nullable String event, Instant receivedAt, String asSent) {}

  /**
   * Money of an attempt that the shop gives back to you through Razorpay (#145).
   *
   * @param order the number of the order
   * @param attempt whose money goes back, counted from 1
   * @param amount such as "29999.00 rupees"
   * @param reason CANCELLED, SENT_BACK when the courier brought the parcel back, RETURNED, PAID_LATE or PAID_TWICE
   * @param status REQUESTED while Razorpay is asked, PENDING while Razorpay sends it, PROCESSED once it is sent, FAILED
   *     or REFUSED when no money went back and a person gives it back
   * @param atRazorpay what Razorpay calls it, such as rfnd_ and 14 letters or digits. Null until Razorpay made it
   * @param endedAt when it was processed, failed or refused. Null until then
   */
  record ExportedRefund(
      String order,
      int attempt,
      String amount,
      String reason,
      String status,
      Instant requestedAt,
      @Nullable String atRazorpay,
      @Nullable Instant endedAt) {}

  /**
   * The cash that you paid on delivery for an order that you returned, which the shop paid back by hand from its bank
   * to the UPI ID or bank account that you gave by phone or email (#402).
   *
   * @param order the number of the order
   * @param amount such as "29999.00 rupees", the whole total of the order
   * @param way UPI, or BANK_TRANSFER for NEFT, RTGS or IMPS
   * @param upiId where a payback by UPI went. Null for a bank transfer
   * @param accountNumber where a bank transfer went. Null for UPI
   * @param ifsc the branch of that account. Null for UPI
   * @param reference the number that the shop's bank gave the payment, which your bank's statement shows too
   */
  record ExportedPayback(
      String order,
      String amount,
      String way,
      @Nullable String upiId,
      @Nullable String accountNumber,
      @Nullable String ifsc,
      String reference,
      Instant paidBackAt) {}

  /**
   * The GST invoice of an order, with your name and address as they stand on it (#155).
   *
   * @param number such as PK/26-27/000123
   * @param order the number of the order
   * @param total such as "29999.00 rupees", GST included
   * @param state as the shop's records name it, such as UTTAR_PRADESH
   */
  record ExportedInvoice(
      String number,
      String order,
      Instant issuedAt,
      String total,
      String name,
      String line1,
      @Nullable String line2,
      String city,
      String state,
      String pincode) {}

  /**
   * The GST paper that takes a whole invoice back (#157).
   *
   * @param number such as CN/26-27/000012
   * @param order the number of the order
   * @param invoice the number of the invoice that it takes back
   * @param reason why, such as SENT_BACK
   * @param total what the invoice asked, such as "29999.00 rupees", GST included
   */
  record ExportedCreditNote(
      String number, String order, String invoice, Instant issuedAt, String reason, String total) {}

  /**
   * The GST paper that went with a replacement, the goods of an invoice sent again at no charge (#434, #435).
   *
   * @param number such as DC/26-27/000001
   * @param order the number of the order
   * @param invoice the number of the invoice whose goods it sent again
   * @param value what the goods are worth, such as "25422.88 rupees" before GST. Nobody pays it
   */
  record ExportedChallan(String number, String order, String invoice, Instant issuedAt, String value) {}

  /**
   * The parcel of an order that left the shop (#149).
   *
   * @param order the number of the order
   * @param courier the courier's name as it is now
   * @param trackingNumber the number that the courier gave the parcel
   * @param deliveredAt when the shop recorded that it reached you (#150). The day on which it did is {@code
   *     deliveredOn} of its order's step (#455). Null while it is on its way, and when it came back
   * @param sentBackAt when it came back to the shop undelivered (#152). Null while it is on its way, and when it
   *     reached you
   */
  record ExportedShipment(
      String order,
      String courier,
      String trackingNumber,
      Instant shippedAt,
      @Nullable Instant deliveredAt,
      @Nullable Instant sentBackAt) {}

  /**
   * @param status such as PACKED
   * @param by "you", "an admin" or "the shop", never which admin
   * @param note the few words of why that came with it, or null
   * @param reason why an admin cancelled the order, such as OUT_OF_STOCK (#153), or null for every other step
   * @param at when the shop recorded the step
   * @param deliveredOn the day on which the courier delivered it, such as 2027-01-02, for the step of a delivery
   *     (#455), or null for every other step
   */
  record ExportedStep(
      String status,
      Instant at,
      String by,
      @Nullable String note,
      @Nullable String reason,
      @Nullable LocalDate deliveredOn) {}

  /**
   * @param what the shop's code for it, such as USER_PASSWORD_CHANGED
   * @param by who did it, never naming anybody else
   * @param about what it was done to, or null when there is nothing
   */
  record ExportedEntry(
      Instant at, String what, String by, @Nullable String about, List<ExportedChange> changes) {}

  record ExportedChange(String what, @Nullable String before, @Nullable String after) {}

  /**
   * @param productNumber what the shop calls the product by
   * @param product its name, or null when the shop no longer knows it
   * @param version the version that you received, such as "Black, 8 GB", or empty
   * @param stars from 1 to 5
   * @param shownAs the name that others see beside it
   * @param status "waiting to be checked", "published" or "not published"
   * @param publishedAt null while it is not published
   */
  record ExportedReview(
      String productNumber,
      @Nullable String product,
      @Nullable String brand,
      String version,
      int stars,
      String title,
      String text,
      String shownAs,
      String status,
      Instant writtenAt,
      Instant lastChangedAt,
      @Nullable Instant publishedAt) {}

  record ExportedStop(String because, Instant since) {}

  record ExportedCompany(String company, String whatItDoes, String whatItGets) {}

  record ExportedGap(String what, String why) {}

  record ExportedPart(String part, String meaning) {}

  static final ExportedCompany AWS =
      new ExportedCompany(
          "Amazon Web Services (AWS), in Mumbai",
          "Runs the computers and the database of the shop, and sends its emails.",
          "Everything in this file, because it is kept on its computers.");

  static final ExportedCompany GOOGLE =
      new ExportedCompany(
          "Google",
          "Tells the shop that you are you when you sign in with Google.",
          "Google tells the shop your email address and that it is confirmed, and learns that you use "
              + OurShop.NAME
              + ".");

  static final ExportedCompany RAZORPAY =
      new ExportedCompany(
          "Razorpay",
          "Takes the payments of orders that are paid online.",
          "The shop tells Razorpay the amount and the number of the order. Razorpay gets what you type into its"
              + " window, such as your card or UPI address, from you, and keeps it under its own privacy notice.");

  static final List<ExportedGap> LEFT_OUT =
      List.of(
          new ExportedGap(
              "Passwords and keys",
              "The shop keeps your password, the secret of an admin's app for codes, and the keys of your"
                  + " sign-ins and of the links in our emails only in a scrambled form that cannot be turned"
                  + " back. They are keys and not information about you, and a copy would help whoever steals"
                  + " this file."),
          new ExportedGap(
              "The server's technical logs",
              "They say what the server did, such as that somebody signed in, with your account number and"
                  + " never your email address. They are kept to find faults and attacks, and not by person."),
          new ExportedGap(
              "Who else changed your account",
              "When an admin changed something of your account, this file says \"an admin\", without their"
                  + " name, email address or account number, because those are their personal data."),
          new ExportedGap(
              "The emails we sent you",
              "Once an email has gone out, its text and your address are wiped. For 30 days the shop keeps"
                  + " which kind of email it was and when, so that it is not sent twice."),
          new ExportedGap(
              "A cart in a browser where you were not signed in",
              "It belongs to that browser until you sign in there, and then it joins your cart."));

  static final List<ExportedPart> EXPLAINED =
      List.of(
          new ExportedPart(
              "account", "Who you are to the shop. It lets you sign in, and the shop writes to its email address."),
          new ExportedPart("addresses", "Where you want your orders to go. A courier gets one with each order."),
          new ExportedPart(
              "devicesSignedIn",
              "Each browser that is signed in to your account, so that you can sign one out on your account"
                  + " page."),
          new ExportedPart(
              "linksForANewPassword",
              "Links that we emailed you to choose a new password, which still work."),
          new ExportedPart(
              "agreements",
              "What you agreed to, which wording it was, and when, because the law asks the shop to show it."),
          new ExportedPart(
              "earlierCopies", "Each time you asked for a copy like this one, and how it was answered."),
          new ExportedPart("cart", "What you put into your cart, kept until you buy it or take it out."),
          new ExportedPart(
              "wishlist", "The products that you saved for later, kept until you take them out."),
          new ExportedPart(
              "orders",
              "Each order that you placed, as you placed it: what you bought, at which price, and where it went,"
                  + " and each step that it took since, with the note that came with it, and for a delivery the day"
                  + " on which the courier delivered it."
                  + " The shop keeps orders for its accounts, which the tax law asks for."),
          new ExportedPart(
              "payments",
              "Each attempt to pay one of your orders online, and what became of it, so that every rupee can be"
                  + " traced. The shop keeps them with the orders."),
          new ExportedPart(
              "paymentMessages",
              "Each message that Razorpay sent the shop about a payment of yours, as it came, because it is how"
                  + " the shop learns that your money was taken. It can hold what you gave Razorpay, such as your"
                  + " email address, phone number or UPI address. The shop keeps each for 90 days."),
          new ExportedPart(
              "refunds",
              "Each refund of money that you paid online, and what became of it, so that every rupee that went back"
                  + " can be traced. The shop keeps them with the orders."),
          new ExportedPart(
              "cashPaybacks",
              "The cash that you paid on delivery for each order that you returned, which the shop paid back by hand,"
                  + " with the UPI ID or bank account that you gave for it and the bank's reference of the payment."
                  + " The shop keeps it with the orders, and forgets where the money went when you delete your"
                  + " account."),
          new ExportedPart(
              "invoices",
              "The GST invoice of each of your orders that was shipped, with your name and address as they stand on"
                  + " it. The tax law asks the shop to keep invoices for years, also after you delete your account."),
          new ExportedPart(
              "creditNotes",
              "The credit note of each of those invoices that was taken back, because the parcel came back to the shop"
                  + " or you returned the order. The shop keeps them as long as the invoices."),
          new ExportedPart(
              "deliveryChallans",
              "The delivery challan of each replacement that the shop sent you at no charge, which names the invoice"
                  + " whose goods it sent again. The tax law asks the shop to keep it as long as the invoices."),
          new ExportedPart(
              "shipments",
              "The courier and the tracking number of each of your orders that left the shop, so that you and the"
                  + " shop can follow the parcel, and when the shop recorded that it reached you or came back to the"
                  + " shop. The shop keeps them with the orders."),
          new ExportedPart(
              "reviews",
              "Each review that you wrote of a product that you received, with the name that you chose to be"
                  + " shown beside it. Others see it only once an admin published it. It is kept until you delete it"
                  + " or your account."),
          new ExportedPart(
              "history",
              "What was done to your account and by your account, so that a change can always be traced."),
          new ExportedPart(
              "emailsStopped",
              "Whether the shop stopped emailing your address, because emails to it came back or were called"
                  + " spam."),
          new ExportedPart("sharedWith", "The companies that handle your data for the shop."),
          new ExportedPart("leftOut", "What the shop keeps and leaves out of this file, and why."));

  static DataExport of(
      Instant madeAt,
      AccountData account,
      @Nullable SavedCart cart,
      List<SavedWish> wishlist,
      List<SavedOrder> orders,
      List<SavedPayment> payments,
      List<SavedPaymentMessage> messages,
      List<SavedRefund> refunds,
      List<SavedPayback> paybacks,
      List<IssuedInvoice> invoices,
      List<IssuedCreditNote> creditNotes,
      List<IssuedChallan> challans,
      List<Shipment> shipments,
      List<SavedReview> reviews,
      List<PersonalEntry> history,
      @Nullable Suppression stop) {
    var companies = new ArrayList<ExportedCompany>(List.of(AWS));
    if (account.linkedToGoogle()) {
      companies.add(GOOGLE);
    }
    Map<OrderId, String> numbers = new HashMap<>();
    orders.forEach(order -> numbers.put(order.id(), order.number()));
    // Only the attempts of the shopper's own orders, whatever payment gave, and Razorpay only when it has one.
    List<SavedPayment> own = payments.stream().filter(payment -> numbers.containsKey(payment.order())).toList();
    List<SavedPaymentMessage> ownMessages =
        messages.stream().filter(message -> numbers.containsKey(message.order())).toList();
    List<SavedRefund> ownRefunds = refunds.stream().filter(refund -> numbers.containsKey(refund.order())).toList();
    if (!own.isEmpty()) {
      companies.add(RAZORPAY);
    }
    return new DataExport(
        ABOUT,
        madeAt,
        new ExportedAccount(
            account.account().value().toString(),
            account.email().value(),
            account.name(),
            account.role() == Role.ADMIN ? "admin" : "shopper",
            account.open(),
            account.joinedAt(),
            account.hasPassword(),
            account.linkedToGoogle(),
            account.authenticatorSince()),
        account.addresses().stream().map(DataExport::address).toList(),
        account.devices().stream()
            .map(device -> new ExportedDevice(device.browser(), device.signedInAt(), device.lastUsedAt()))
            .toList(),
        account.newPasswordLinksUntil().stream().map(ExportedLink::new).toList(),
        account.consents().stream()
            .map(
                consent ->
                    new ExportedAgreement(
                        purpose(consent.purpose()),
                        consent.policyVersion(),
                        consent.from(),
                        consent.until()))
            .toList(),
        account.earlierRequests().stream()
            .map(
                request ->
                    new ExportedCopy(request.askedAt(), request.answeredAt(), outcome(request.status())))
            .toList(),
        cart == null ? null : cart(cart),
        wishlist.stream()
            .map(
                wish ->
                    new ExportedWish(
                        wish.product().toString(), wish.name(), wish.brand(), wish.addedAt()))
            .toList(),
        orders.stream().map(DataExport::order).toList(),
        own.stream()
            .map(
                payment ->
                    new ExportedPayment(
                        numbers.get(payment.order()),
                        payment.attempt(),
                        rupees(payment.amount()),
                        payment.status().name(),
                        payment.startedAt(),
                        payment.razorpayOrderId(),
                        payment.razorpayPaymentId(),
                        payment.capturedAt()))
            .toList(),
        ownMessages.stream()
            .map(
                message ->
                    new ExportedPaymentMessage(
                        numbers.get(message.order()),
                        message.attempt(),
                        message.event(),
                        message.receivedAt(),
                        message.body()))
            .toList(),
        ownRefunds.stream()
            .map(
                refund ->
                    new ExportedRefund(
                        numbers.get(refund.order()),
                        refund.attempt(),
                        rupees(refund.amount()),
                        refund.reason().name(),
                        refund.status().name(),
                        refund.requestedAt(),
                        refund.razorpayRefundId(),
                        refund.endedAt()))
            .toList(),
        paybacks.stream()
            .map(
                payback ->
                    new ExportedPayback(
                        payback.number(),
                        rupees(payback.amount()),
                        payback.way(),
                        payback.upiId(),
                        payback.accountNumber(),
                        payback.ifsc(),
                        payback.reference(),
                        payback.paidBackAt()))
            .toList(),
        invoices.stream()
            .filter(invoice -> numbers.containsKey(invoice.order()))
            .map(invoice -> invoice(invoice, numbers.get(invoice.order())))
            .toList(),
        creditNotes.stream()
            .filter(note -> numbers.containsKey(note.order()))
            .map(
                note ->
                    new ExportedCreditNote(
                        note.number(),
                        numbers.get(note.order()),
                        note.invoice(),
                        note.issuedAt(),
                        note.reason().name(),
                        rupees(note.total())))
            .toList(),
        challans.stream()
            .filter(challan -> numbers.containsKey(challan.order()))
            .map(
                challan ->
                    new ExportedChallan(
                        challan.number(),
                        numbers.get(challan.order()),
                        challan.invoice(),
                        challan.issuedAt(),
                        rupees(challan.value())))
            .toList(),
        shipments.stream()
            .filter(parcel -> numbers.containsKey(parcel.order()))
            .map(
                parcel ->
                    new ExportedShipment(
                        numbers.get(parcel.order()),
                        parcel.courier(),
                        parcel.trackingNumber(),
                        parcel.recordedAt(),
                        parcel.deliveredAt(),
                        parcel.sentBackAt()))
            .toList(),
        reviews.stream().map(DataExport::review).toList(),
        history.stream().map(DataExport::entry).toList(),
        stop == null ? null : new ExportedStop(because(stop.reason()), stop.since()),
        List.copyOf(companies),
        LEFT_OUT,
        EXPLAINED);
  }

  private static ExportedReview review(SavedReview review) {
    return new ExportedReview(
        review.product().toString(),
        review.productName(),
        review.brand(),
        review.version(),
        review.rating(),
        review.title(),
        review.text(),
        review.shownAs(),
        switch (review.status()) {
          case PENDING -> "waiting to be checked";
          case PUBLISHED -> "published";
          case REJECTED -> "not published" + whyNotPublished(review.rejectionReason());
        },
        review.writtenAt(),
        review.changedAt(),
        review.publishedAt());
  }

  /** Why the shop did not publish a review (#161), in the words that the shopper reads beside it on the page. */
  private static String whyNotPublished(@Nullable RejectionReason reason) {
    if (reason == null) {
      return "";
    }
    return switch (reason) {
      case ABUSIVE -> ": it has abusive, hateful or obscene words";
      case PERSONAL_DETAILS -> ": it has personal details, such as a phone number, an email or an address";
      case NOT_ABOUT_THE_PRODUCT -> ": it is not about this product";
      case ADVERTISING -> ": it advertises something, or has a link";
    };
  }

  private static ExportedAddress address(AccountData.KeptAddress kept) {
    DeliveryAddress address = kept.address();
    return new ExportedAddress(
        kept.isDefault(),
        address.name(),
        address.phone(),
        address.line1(),
        address.line2(),
        address.landmark(),
        address.city(),
        address.state().name(),
        address.pincode(),
        kept.savedAt());
  }

  private static ExportedCart cart(SavedCart cart) {
    return new ExportedCart(
        cart.createdAt(),
        cart.changedAt(),
        cart.lines().stream()
            .map(
                line ->
                    new ExportedCartLine(
                        line.sku().value().toString(),
                        line.product(),
                        line.brand(),
                        line.choices(),
                        line.quantity(),
                        line.addedAt()))
            .toList());
  }

  private static ExportedOrder order(SavedOrder order) {
    SavedOrder.Address address = order.deliverTo();
    return new ExportedOrder(
        order.number(),
        order.placedAt(),
        order.status(),
        "CASH_ON_DELIVERY".equals(order.paymentMethod()) ? "cash on delivery" : "online",
        rupees(order.total()),
        order.coupon(),
        order.coupon() == null ? null : rupees(order.discount()),
        new ExportedOrderAddress(
            address.name(),
            address.phone(),
            address.line1(),
            address.line2(),
            address.landmark(),
            address.city(),
            address.state(),
            address.pincode()),
        order.lines().stream()
            .map(
                line ->
                    new ExportedOrderLine(
                        line.product(), line.brand(), line.choices(), line.quantity(), rupees(line.unitPrice())))
            .toList(),
        order.history().stream()
            .map(
                step ->
                    new ExportedStep(
                        step.status(), step.at(), mover(step.by()), step.note(), step.reason(), step.deliveredOn()))
            .toList());
  }

  private static ExportedInvoice invoice(IssuedInvoice invoice, String order) {
    var buyer = invoice.buyer();
    return new ExportedInvoice(
        invoice.number(),
        order,
        invoice.issuedAt(),
        rupees(invoice.total()),
        buyer.name(),
        buyer.line1(),
        buyer.line2(),
        buyer.city(),
        buyer.state().name(),
        buyer.pincode());
  }

  /** The words of who moved an order: SHOPPER, ADMIN or SYSTEM as the order service writes them. */
  private static String mover(String by) {
    return switch (by) {
      case "SHOPPER" -> "you";
      case "ADMIN" -> "an admin";
      case "SYSTEM" -> "the shop";
      default -> throw new IllegalArgumentException("nobody moves an order as " + by);
    };
  }

  private static String rupees(Money amount) {
    return BigDecimal.valueOf(amount.paise(), 2).toPlainString() + " rupees";
  }

  private static ExportedEntry entry(PersonalEntry entry) {
    return new ExportedEntry(
        entry.happenedAt(),
        entry.action().name(),
        by(entry.by()),
        about(entry),
        entry.changes().stream().map(DataExport::change).toList());
  }

  private static ExportedChange change(AuditEntry.Change change) {
    return new ExportedChange(change.field().name(), change.before(), change.after());
  }

  private static String by(PersonalEntry.By by) {
    return switch (by) {
      case THEM -> "you";
      case AN_ADMIN -> "an admin";
      case ANOTHER_SHOPPER -> "another shopper";
      case STRANGER -> "somebody who was not signed in";
      case SHOP -> "the shop";
      case OPERATOR -> "somebody who looks after the shop's server";
    };
  }

  private static @Nullable String about(PersonalEntry entry) {
    return switch (entry.about()) {
      case THEIR_ACCOUNT -> "your account";
      case ANOTHER_ACCOUNT -> "another account";
      case OTHER -> entry.subject();
      case NOTHING -> null;
    };
  }

  private static String purpose(ConsentPurpose purpose) {
    return switch (purpose) {
      case TERMS_AND_PRIVACY -> "the terms and the privacy policy";
      case MARKETING_EMAILS -> "offers and news by email";
    };
  }

  private static String outcome(DataRequestStatus status) {
    return switch (status) {
      case DONE -> "made";
      case FAILED -> "failed";
      case STARTED -> "not finished";
    };
  }

  private static String because(SuppressionReason reason) {
    return switch (reason) {
      case BOUNCE -> "Emails to your address came back: the mailbox does not exist.";
      case COMPLAINT -> "One of our emails was called spam in your mailbox.";
    };
  }

  /** Nobody's data belongs into a log. */
  @Override
  public String toString() {
    return "[data export]";
  }
}
