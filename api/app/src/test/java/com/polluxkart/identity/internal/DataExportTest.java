package com.polluxkart.identity.internal;

import static com.polluxkart.cart.Store.ITEMS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.identity.api.AccountData;
import com.polluxkart.identity.api.DataExportApi;
import com.polluxkart.identity.api.Role;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.api.IssuedCreditNote;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.notification.api.DataExportedEmail;
import com.polluxkart.order.internal.CancelReason;
import com.polluxkart.order.internal.Move;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderStates;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.payment.api.PaymentDataApi;
import com.polluxkart.payment.api.SavedPaymentMessage;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import com.polluxkart.shipping.api.RecordShipment;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A shopper's copy of their own data (#166), asked for as the website asks. Two shoppers have data of every
 * kind, and nothing of one is in the file of the other, nor any secret of either.
 */
class DataExportTest extends IdentityIntegrationTest {

  private static final String EXPORT = "/api/v1/me/data-export";
  private static final String RAHUL = "rahul.verma.made.up@gmail.com";
  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
  private static final JsonMapper JSON = new JsonMapper();

  private static final String ON_A_PHONE =
      "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile"
          + " Safari/537.36";
  private static final String ON_A_LAPTOP =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0";

  private static final Map<String, Object> PRIYAS_HOME =
      Map.of(
          "name", "Priya Sharma",
          "phone", "9876543210",
          "line1", "Flat 4B, Lotus Apartments",
          "line2", "Baner Road",
          "landmark", "Next to the post office",
          "city", "Pune",
          "state", "MAHARASHTRA",
          "pincode", "411045");

  private static final Map<String, Object> RAHULS_HOME =
      Map.of(
          "name", "Rahul Verma",
          "phone", "9123456780",
          "line1", "221 Lake View Colony",
          "line2", "Shyamla Hills",
          "landmark", "Behind the water tank",
          "city", "Bhopal",
          "state", "MADHYA_PRADESH",
          "pincode", "462013");

  private static final List<String> PARTS =
      List.of(
          "about",
          "madeAt",
          "account",
          "addresses",
          "devicesSignedIn",
          "linksForANewPassword",
          "agreements",
          "earlierCopies",
          "cart",
          "wishlist",
          "orders",
          "payments",
          "paymentMessages",
          "refunds",
          "cashPaybacks",
          "invoices",
          "creditNotes",
          "deliveryChallans",
          "shipments",
          "reviews",
          "history",
          "emailsStopped",
          "sharedWith",
          "leftOut",
          "explained");

  @Autowired private People people;
  @Autowired private Sessions sessions;
  @Autowired private DataExportApi exports;
  @Autowired private OrderStates states;
  @Autowired private PaymentDataApi payments;
  @Autowired private InvoiceApi invoices;
  @Autowired private ShippingApi shipping;
  @Autowired private PlatformTransactionManager transactions;

  /** Why an admin cancelled Priya's order, which only her copy holds. */
  private static final String CANCELLED_BECAUSE = "The courier cannot reach Baner Road this week.";

  /** What somebody has in the shop: what belongs into their file, and what never does. */
  private record Shopper(UUID id, Browser browser, List<String> personal, List<String> secrets) {}

  @BeforeEach
  void noAddressIsStopped() {
    database.update("DELETE FROM notification.email_suppressions");
  }

  @AfterEach
  void taxSettingsAsANewShopHasThem() {
    TaxSettingsPage.asANewShopHasThem(database);
  }

  @Test
  void eachOfTwoShoppersGetsOnlyTheirOwnDataAndNoSecret(CapturedOutput output) {
    Person admin = people.admin(port);
    var store = new Store(admin.browser(), database);
    List<String> phone = store.phone("Galaxy A56");
    store.receive(phone.get(0), 20);
    store.receive(phone.get(1), 20);
    String a56 = store.productOf(phone.get(0), database);
    String a17Phone = store.phone("Galaxy A17").get(0);
    String a17 = store.productOf(a17Phone, database);
    UUID priyaId = addAccount(PRIYA);
    UUID rahulId = addAccount(RAHUL);
    // An admin closes Priya's account for a moment, which signs her out everywhere.
    assertThat(admin.browser().put(status(priyaId), Map.of("status", "DISABLED")).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofSeconds(1));
    assertThat(admin.browser().put(status(priyaId), Map.of("status", "ACTIVE")).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofSeconds(1));
    Shopper priya = everything(priyaId, PRIYA, PRIYAS_HOME, ON_A_PHONE, phone.get(0), a56, "BOUNCE");
    Shopper rahul = everything(rahulId, RAHUL, RAHULS_HOME, ON_A_LAPTOP, phone.get(1), a17, "COMPLAINT");
    // An admin packs Priya's order, and then cancels it, saying why (#146), with a reason from the list (#153).
    var priyasOrder =
        new OrderId(database.queryForObject("SELECT id FROM orders.orders WHERE user_id = ?", UUID.class, priyaId));
    Mover anAdmin = Mover.admin(new UserId(admin.id()));
    CLOCK.advance(Duration.ofSeconds(1));
    states.move(
        new Move(priyasOrder, OrderStatus.CONFIRMED, OrderStatus.PACKED, anAdmin, null, UUID.randomUUID()));
    CLOCK.advance(Duration.ofSeconds(1));
    Instant cancelledAt = CLOCK.instant();
    states.move(
        new Move(
            priyasOrder,
            OrderStatus.PACKED,
            OrderStatus.CANCELLED,
            anAdmin,
            CANCELLED_BECAUSE,
            CancelReason.ADDRESS_NOT_REACHABLE,
            UUID.randomUUID()));
    // Each tried to pay their order once (#138).
    UUID rahulsOrder = database.queryForObject("SELECT id FROM orders.orders WHERE user_id = ?", UUID.class, rahulId);
    attempted(priyasOrder.value(), 5_999_800L, "order_PriyasAttempt0");
    attempted(rahulsOrder, totalOf(rahulsOrder), "order_RahulsAttempt0");
    database.update(
        """
        UPDATE payment.payments
           SET status = 'CAPTURED', razorpay_payment_id = 'pay_RahulsPayment0', captured_at = '2026-12-23T10:30:00Z'
         WHERE order_id = ?
        """,
        rahulsOrder);
    // R11 of #145: a part of Rahul's money went back.
    database.update(
        """
        INSERT INTO payment.refunds
               (payment_id, order_id, idempotency_key, amount_paise, currency, reason, status, requested_at,
                next_check_at)
        SELECT id, order_id, gen_random_uuid(), 10000, 'INR', 'PAID_TWICE', 'REQUESTED', '2026-12-23T11:00:00Z', 'infinity'
          FROM payment.payments WHERE order_id = ?
        """,
        rahulsOrder);
    // E1 of #155: each order has its invoice, whose number is the next one of the shop.
    TaxSettingsPage.complete(admin.browser());
    IssuedInvoice priyasInvoice = invoices.issue(invoiceOf(priyasOrder.value()));
    IssuedInvoice rahulsInvoice = invoices.issue(invoiceOf(rahulsOrder));
    // E1 of #157: Priya's parcel came back, and Rahul returned his order.
    IssuedCreditNote priyasNote = invoices.issueCreditNote(priyasOrder, CreditNoteReason.SENT_BACK);
    IssuedCreditNote rahulsNote = invoices.issueCreditNote(new OrderId(rahulsOrder), CreditNoteReason.RETURNED);
    // E1 of #149: each order left the shop with a parcel of its own.
    Answer added =
        admin
            .browser()
            .post(
                "/api/v1/admin/shipping/couriers",
                Map.of(
                    "name", "Export " + UUID.randomUUID().toString().substring(0, 8),
                    "trackingPage", "https://courier.example/track/{number}"));
    assertThat(added.status()).as(added.body()).isEqualTo(201);
    var courier = new CourierId(UUID.fromString(JSON.readTree(added.body()).path("id").asString()));
    UUID priyasKey = UUID.randomUUID();
    Shipment priyasParcel =
        shipping.record(new RecordShipment(priyasOrder, new Parcel(courier, "AWB-PRIYA-1"), priyasKey));
    shipping.record(new RecordShipment(new OrderId(rahulsOrder), new Parcel(courier, "AWB-RAHUL-1"), UUID.randomUUID()));
    // S5 of #150: Priya's parcel reached her. X3 of #152: Rahul's came back to the shop.
    Instant priyaGotIt = Instant.parse("2026-12-27T10:00:00.123456Z");
    shipping.markDelivered(priyasOrder, priyasKey, priyaGotIt);
    Instant rahulsCameBack = Instant.parse("2026-12-28T09:00:00.654321Z");
    shipping.markSentBack(new OrderId(rahulsOrder), rahulsCameBack);
    // D1 of #140: Razorpay told the shop of each payment, and of one that is nobody's attempt.
    String priyasMessage = message("payment.authorized", "pay_PriyasPayment0", "order_PriyasAttempt0", "priya.sharma@okaxis");
    String rahulsMessage = message("payment.captured", "pay_RahulsPayment0", "order_RahulsAttempt0", "rahul.verma@oksbi");
    message("payment.captured", "pay_StrangersPaymt", "order_NobodysAttempt", "stranger@okicici");
    // E1 of #160: each wrote a review, and Priya's is published, as #161's admin will. Rahul's is of the product that
    // he wished, because the product number of the other is one of Priya's values.
    reviewed(priyaId, priyasOrder.value(), phone.get(0), a56, "Battery lasts two days", "Priya", priyaGotIt);
    reviewed(rahulId, rahulsOrder, a17Phone, a17, "Rahul's own words about it", "Rahul V", null);
    // A guest's cart belongs to a browser, and to nobody's account.
    Browser guest = browser();
    assertThat(guest.post(ITEMS, Map.of("sku", phone.get(1), "quantity", 3)).status()).isEqualTo(200);
    String google = "31769150350006150715113082367";
    // A second later, so that the history has one order.
    CLOCK.advance(Duration.ofSeconds(1));
    withGoogle(browser(), google, RAHUL);
    awaitListeners();
    List<String> adminsOwn =
        List.of(admin.id().toString(), emailOf(admin.id()), guest.cookie("__Host-pk_cart"));

    JsonNode priyas = export(priya.browser());
    JsonNode rahuls = export(rahul.browser());

    String priyasFile = JSON.writeValueAsString(priyas);
    String rahulsFile = JSON.writeValueAsString(rahuls);
    Logs.assertNeverMention(
        priyasFile,
        everyValue(rahul, List.of(google, "rahul.verma@oksbi", "stranger@okicici"), adminsOwn, priya.secrets()));
    Logs.assertNeverMention(
        rahulsFile, everyValue(priya, List.of("priya.sharma@okaxis", "stranger@okicici"), adminsOwn, rahul.secrets()));
    assertThat(priyasFile).contains(priya.personal());
    assertThat(rahulsFile).contains(rahul.personal());

    assertThat(priyas.propertyNames()).containsExactlyElementsOf(PARTS);
    assertThat(priyas.path("madeAt").asString()).isEqualTo(CLOCK.instant().toString());
    JsonNode account = priyas.path("account");
    assertThat(account.path("accountNumber").asString()).isEqualTo(priyaId.toString());
    assertThat(account.path("email").asString()).isEqualTo(PRIYA);
    assertThat(account.path("name").asString()).isEqualTo("Priya Sharma");
    assertThat(account.path("kind").asString()).isEqualTo("shopper");
    assertThat(account.path("open").asBoolean()).isTrue();
    assertThat(account.path("signsInWithPassword").asBoolean()).isTrue();
    assertThat(account.path("signsInWithGoogle").asBoolean()).isFalse();
    assertThat(account.path("appForCodesSince").isNull()).isTrue();
    assertThat(rahuls.path("account").path("signsInWithGoogle").asBoolean()).isTrue();

    assertThat(priyas.path("addresses")).hasSize(2);
    assertThat(texts(priyas.path("addresses"), "line1"))
        .containsExactly("Flat 4B, Lotus Apartments", "A second home of Priya Sharma");
    assertThat(priyas.path("addresses").get(0).path("isDefault").asBoolean()).isTrue();
    assertThat(priyas.path("addresses").get(0).path("state").asString()).isEqualTo("MAHARASHTRA");
    assertThat(texts(priyas.path("devicesSignedIn"), "browser")).containsExactly("Chrome on Android");
    assertThat(texts(rahuls.path("devicesSignedIn"), "browser")).contains("Firefox on Windows");
    assertThat(priyas.path("linksForANewPassword")).hasSize(1);
    assertThat(texts(priyas.path("agreements"), "to"))
        .containsExactlyInAnyOrder("the terms and the privacy policy", "offers and news by email");
    assertThat(priyas.path("agreements"))
        .allSatisfy(
            agreement -> {
              assertThat(Instant.parse(agreement.path("from").asString())).isBefore(CLOCK.instant());
              assertThat(agreement.path("until").isNull()).isTrue();
            });
    assertThat(priyas.path("earlierCopies")).isEmpty();
    assertThat(rahuls.path("earlierCopies")).as("Priya's copy is hers").isEmpty();

    JsonNode line = priyas.path("cart").path("lines").get(0);
    assertThat(priyas.path("cart").path("lines")).hasSize(1);
    assertThat(line.path("versionNumber").asString()).isEqualTo(phone.get(0));
    assertThat(line.path("product").asString()).isEqualTo("Galaxy A56");
    assertThat(line.path("brand").asString()).isEqualTo("Samsung");
    assertThat(line.path("choices").asString()).contains("Black");
    assertThat(line.path("quantity").asInt()).isEqualTo(2);
    assertThat(priyas.path("wishlist")).hasSize(1);
    JsonNode wish = priyas.path("wishlist").get(0);
    assertThat(wish.path("productNumber").asString()).isEqualTo(a56);
    assertThat(wish.path("product").asString()).isEqualTo("Galaxy A56");
    assertThat(wish.path("brand").asString()).isEqualTo("Samsung");
    assertThat(Instant.parse(wish.path("savedAt").asString())).isBeforeOrEqualTo(CLOCK.instant());
    assertThat(texts(rahuls.path("wishlist"), "product")).containsExactly("Galaxy A17");
    assertThat(priyas.path("orders")).hasSize(1);
    JsonNode order = priyas.path("orders").get(0);
    assertThat(order.path("number").asString()).matches("PK[0-9]{4}-[0-9]{5,}");
    assertThat(order.path("status").asString()).isEqualTo("CANCELLED");
    assertThat(order.path("payment").asString()).isEqualTo("cash on delivery");
    assertThat(order.path("total").asString()).isEqualTo("59998.00 rupees");
    assertThat(order.path("deliverTo").path("line1").asString()).isEqualTo("Flat 4B, Lotus Apartments");
    assertThat(order.path("deliverTo").path("state").asString()).isEqualTo("MAHARASHTRA");
    assertThat(order.path("lines")).hasSize(1);
    JsonNode bought = order.path("lines").get(0);
    assertThat(bought.path("product").asString()).isEqualTo("Galaxy A56");
    assertThat(bought.path("brand").asString()).isEqualTo("Samsung");
    assertThat(bought.path("choices").asString()).isEqualTo("Black");
    assertThat(bought.path("quantity").asInt()).isEqualTo(2);
    assertThat(bought.path("priceOfOne").asString()).isEqualTo("29999.00 rupees");
    assertThat(rahuls.path("orders")).hasSize(1);
    assertThat(rahuls.path("orders").get(0).path("deliverTo").path("city").asString()).isEqualTo("Bhopal");
    JsonNode steps = order.path("history");
    assertThat(texts(steps, "status")).containsExactly("CONFIRMED", "PACKED", "CANCELLED");
    assertThat(texts(steps, "by")).containsExactly("you", "an admin", "an admin");
    assertThat(steps.get(0).path("note").isNull()).isTrue();
    assertThat(steps.get(1).path("note").isNull()).isTrue();
    assertThat(steps.get(2).path("note").asString()).isEqualTo(CANCELLED_BECAUSE);
    assertThat(steps.get(0).path("reason").isNull()).isTrue();
    assertThat(steps.get(1).path("reason").isNull()).isTrue();
    assertThat(steps.get(2).path("reason").asString()).isEqualTo("ADDRESS_NOT_REACHABLE");
    assertThat(steps.get(2).propertyNames()).containsExactly("status", "at", "by", "note", "reason", "deliveredOn");
    assertThat(steps.get(2).path("deliveredOn").isNull()).as("only a delivery has a day, #455").isTrue();
    assertThat(Instant.parse(steps.get(2).path("at").asString())).isEqualTo(cancelledAt);
    assertThat(texts(rahuls.path("orders").get(0).path("history"), "status")).containsExactly("CONFIRMED");
    assertThat(rahulsFile).as("Priya's notes are hers").doesNotContain(CANCELLED_BECAUSE);

    assertThat(history(priyas))
        .containsExactly(
            "USER_MARKETING_EMAILS_ALLOWED by you about your account",
            "USER_ENABLED by an admin about your account",
            "USER_DISABLED by an admin about your account");
    JsonNode disabled = priyas.path("history").get(2).path("changes");
    assertThat(disabled).hasSize(1);
    assertThat(disabled.get(0).path("what").asString()).isEqualTo("USER_STATUS");
    assertThat(disabled.get(0).path("before").asString()).isEqualTo("ACTIVE");
    assertThat(disabled.get(0).path("after").asString()).isEqualTo("DISABLED");
    assertThat(history(rahuls))
        .containsExactly(
            "USER_LINKED_TO_GOOGLE by you about your account",
            "USER_MARKETING_EMAILS_ALLOWED by you about your account");
    assertThat(priyas.path("emailsStopped").path("because").asString()).contains("came back");
    assertThat(rahuls.path("emailsStopped").path("because").asString()).contains("spam");
    assertThat(priyas.path("payments")).hasSize(1);
    JsonNode payment = priyas.path("payments").get(0);
    assertThat(payment.path("order").asString()).isEqualTo(order.path("number").asString());
    assertThat(payment.path("attempt").asInt()).isEqualTo(1);
    assertThat(payment.path("amount").asString()).isEqualTo("59998.00 rupees");
    assertThat(payment.path("status").asString()).isEqualTo("CREATED");
    assertThat(payment.path("atRazorpay").asString()).isEqualTo("order_PriyasAttempt0");
    assertThat(payment.path("paymentAtRazorpay").isNull()).as("nothing is paid yet").isTrue();
    assertThat(payment.path("takenAt").isNull()).isTrue();
    assertThat(texts(rahuls.path("payments"), "atRazorpay")).containsExactly("order_RahulsAttempt0");
    // A7 of #139: Rahul's is paid, and his copy says by what and when.
    JsonNode paid = rahuls.path("payments").get(0);
    assertThat(paid.path("status").asString()).isEqualTo("CAPTURED");
    assertThat(paid.path("paymentAtRazorpay").asString()).isEqualTo("pay_RahulsPayment0");
    assertThat(Instant.parse(paid.path("takenAt").asString())).isEqualTo(Instant.parse("2026-12-23T10:30:00Z"));
    assertThat(rahulsFile).as("Priya's attempts are hers").doesNotContain("order_PriyasAttempt0");
    assertThat(priyas.path("paymentMessages"))
        .singleElement()
        .satisfies(
            message -> {
              assertThat(message.path("order").asString()).isEqualTo(order.path("number").asString());
              assertThat(message.path("attempt").asInt()).isEqualTo(1);
              assertThat(message.path("event").asString()).isEqualTo("payment.authorized");
              assertThat(message.path("asSent").asString()).as("exactly as it came").isEqualTo(priyasMessage);
            });
    assertThat(rahuls.path("paymentMessages"))
        .singleElement()
        .satisfies(message -> assertThat(message.path("asSent").asString()).isEqualTo(rahulsMessage));
    assertThat(priyasFile).doesNotContain("order_RahulsAttempt0");
    assertThat(priyas.path("refunds")).isEmpty();
    assertThat(rahuls.path("refunds"))
        .singleElement()
        .satisfies(
            refund -> {
              assertThat(refund.path("order").asString()).isEqualTo(rahuls.path("orders").get(0).path("number").asString());
              assertThat(refund.path("attempt").asInt()).isEqualTo(1);
              assertThat(refund.path("amount").asString()).isEqualTo("100.00 rupees");
              assertThat(refund.path("reason").asString()).isEqualTo("PAID_TWICE");
              assertThat(refund.path("status").asString()).isEqualTo("REQUESTED");
              assertThat(Instant.parse(refund.path("requestedAt").asString()))
                  .isEqualTo(Instant.parse("2026-12-23T11:00:00Z"));
              assertThat(refund.path("atRazorpay").isNull()).isTrue();
              assertThat(refund.path("endedAt").isNull()).isTrue();
            });
    assertThat(priyas.path("invoices"))
        .singleElement()
        .satisfies(
            invoice -> {
              assertThat(invoice.propertyNames())
                  .containsExactly(
                      "number", "order", "issuedAt", "total", "name", "line1", "line2", "city", "state", "pincode");
              assertThat(invoice.path("number").asString()).isEqualTo(priyasInvoice.number());
              assertThat(invoice.path("order").asString()).isEqualTo(order.path("number").asString());
              assertThat(Instant.parse(invoice.path("issuedAt").asString())).isEqualTo(priyasInvoice.issuedAt());
              assertThat(invoice.path("total").asString()).isEqualTo("59998.00 rupees");
              assertThat(invoice.path("name").asString()).isEqualTo("Priya Sharma");
              assertThat(invoice.path("line1").asString()).isEqualTo("Flat 4B, Lotus Apartments");
              assertThat(invoice.path("line2").asString()).isEqualTo("Baner Road");
              assertThat(invoice.path("city").asString()).isEqualTo("Pune");
              assertThat(invoice.path("state").asString()).isEqualTo("MAHARASHTRA");
              assertThat(invoice.path("pincode").asString()).isEqualTo("411045");
            });
    assertThat(texts(rahuls.path("invoices"), "number")).containsExactly(rahulsInvoice.number());
    assertThat(priyas.path("creditNotes"))
        .singleElement()
        .satisfies(
            note -> {
              assertThat(note.propertyNames())
                  .containsExactly("number", "order", "invoice", "issuedAt", "reason", "total");
              assertThat(note.path("number").asString()).isEqualTo(priyasNote.number());
              assertThat(note.path("order").asString()).isEqualTo(order.path("number").asString());
              assertThat(note.path("invoice").asString()).isEqualTo(priyasInvoice.number());
              assertThat(Instant.parse(note.path("issuedAt").asString())).isEqualTo(priyasNote.issuedAt());
              assertThat(note.path("reason").asString()).isEqualTo("SENT_BACK");
              assertThat(note.path("total").asString()).isEqualTo("59998.00 rupees");
            });
    assertThat(texts(rahuls.path("creditNotes"), "number")).containsExactly(rahulsNote.number());
    assertThat(priyas.path("deliveryChallans")).as("nothing was replaced, #435").isEmpty();
    assertThat(rahuls.path("deliveryChallans")).isEmpty();
    assertThat(priyas.path("shipments"))
        .singleElement()
        .satisfies(
            parcel -> {
              assertThat(parcel.propertyNames())
                  .containsExactly("order", "courier", "trackingNumber", "shippedAt", "deliveredAt", "sentBackAt");
              assertThat(parcel.path("order").asString()).isEqualTo(order.path("number").asString());
              assertThat(parcel.path("courier").asString()).isEqualTo(priyasParcel.courier());
              assertThat(parcel.path("trackingNumber").asString()).isEqualTo("AWB-PRIYA-1");
              assertThat(Instant.parse(parcel.path("shippedAt").asString())).isEqualTo(priyasParcel.recordedAt());
              assertThat(Instant.parse(parcel.path("deliveredAt").asString())).isEqualTo(priyaGotIt);
              assertThat(parcel.path("sentBackAt").isNull()).as("delivered, so it never came back").isTrue();
            });
    assertThat(texts(rahuls.path("shipments"), "trackingNumber")).containsExactly("AWB-RAHUL-1");
    assertThat(rahuls.path("shipments").get(0).required("deliveredAt").isNull()).as("came back").isTrue();
    assertThat(Instant.parse(rahuls.path("shipments").get(0).required("sentBackAt").asString()))
        .as("X3 of #152")
        .isEqualTo(rahulsCameBack);
    assertThat(payments.messagesOf(List.of(priyasOrder)))
        .as("payment gives the messages of the orders asked about, and no others")
        .extracting(SavedPaymentMessage::body)
        .containsExactly(priyasMessage);
    assertThat(priyas.path("reviews")).hasSize(1);
    JsonNode review = priyas.path("reviews").get(0);
    assertThat(review.path("productNumber").asString()).isEqualTo(a56);
    assertThat(review.path("product").asString()).isEqualTo("Galaxy A56");
    assertThat(review.path("brand").asString()).isEqualTo("Samsung");
    assertThat(review.path("version").asString()).isEqualTo("Black");
    assertThat(review.path("stars").asInt()).isEqualTo(4);
    assertThat(review.path("title").asString()).isEqualTo("Battery lasts two days");
    assertThat(review.path("text").asString()).isEqualTo("Written by hand.\nIn two lines.");
    assertThat(review.path("shownAs").asString()).isEqualTo("Priya");
    assertThat(review.path("status").asString()).isEqualTo("published");
    assertThat(Instant.parse(review.path("publishedAt").asString())).isEqualTo(priyaGotIt);
    assertThat(priyasFile).doesNotContain("Rahul's own words about it", "Rahul V");
    assertThat(texts(rahuls.path("reviews"), "title")).containsExactly("Rahul's own words about it");
    assertThat(rahuls.path("reviews").get(0).path("status").asString()).isEqualTo("waiting to be checked");
    assertThat(rahuls.path("reviews").get(0).path("publishedAt").isNull()).isTrue();
    assertThat(rahulsFile).doesNotContain("Battery lasts two days");
    assertThat(texts(priyas.path("sharedWith"), "company"))
        .containsExactly("Amazon Web Services (AWS), in Mumbai", "Razorpay");
    assertThat(texts(rahuls.path("sharedWith"), "company"))
        .containsExactly("Amazon Web Services (AWS), in Mumbai", "Google", "Razorpay");
    assertThat(texts(priyas.path("leftOut"), "what"))
        .contains("Passwords and keys", "The server's technical logs", "Who else changed your account");
    assertThat(texts(priyas.path("explained"), "part"))
        .as("every part is explained")
        .containsExactlyElementsOf(PARTS.subList(2, PARTS.size() - 1));

    Logs.assertNeverMention(
        output, "Priya Sharma", "Rahul Verma", "9876543210", "9123456780", "Lotus Apartments", "Lake View");
    assertThat(Logs.withEvent(output, "data_exported"))
        .extracting(log -> log.path("userId").asString())
        .containsExactly(priyaId.toString(), rahulId.toString());
  }

  @Test
  void theNextCopySaysWhenTheLastOneWasMadeAndTheShopWritesEachDown() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    export(browser);
    Instant first = CLOCK.instant();
    awaitListeners();
    CLOCK.advance(Duration.ofMinutes(5));

    JsonNode second = export(browser);
    awaitListeners();

    assertThat(second.path("earlierCopies")).hasSize(1);
    JsonNode copy = second.path("earlierCopies").get(0);
    assertThat(copy.path("askedAt").asString()).isEqualTo(first.toString());
    assertThat(copy.path("answeredAt").asString()).isEqualTo(first.toString());
    assertThat(copy.path("outcome").asString()).isEqualTo("made");
    assertThat(history(second)).containsExactly("USER_DATA_EXPORTED by you about your account");
    assertThat(
            database.queryForList(
                "SELECT kind || ' ' || status FROM identity.data_requests WHERE user_id = ? ORDER BY asked_at",
                String.class,
                priya))
        .containsExactly("EXPORT DONE", "EXPORT DONE");
    assertThat(
            database.queryForObject(
                """
                SELECT count(*) FROM audit.audit_log
                 WHERE action = 'USER_DATA_EXPORTED' AND subject = ? AND actor = 'CUSTOMER' AND actor_id = ?
                """,
                Integer.class,
                priya.toString(),
                priya))
        .isEqualTo(2);
  }

  @Test
  void eachCopyIsEmailedToTheAccountOnce() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);

    export(browser);
    awaitListeners();

    UUID request =
        database.queryForObject(
            "SELECT id FROM identity.data_requests WHERE user_id = ?", UUID.class, priya);
    assertThat(INBOX)
        .filteredOn(sent -> sent.key().startsWith("identity.data_exported/"))
        .singleElement()
        .satisfies(
            sent -> {
              assertThat(sent.key()).isEqualTo("identity.data_exported/" + request);
              assertThat(sent.to()).isEqualTo(PRIYA);
              assertThat(sent.email()).isEqualTo(new DataExportedEmail(CLOCK.instant()));
            });
  }

  @Test
  void anAdminsCopySaysAnotherAccountAndNamesNobody() {
    Person admin = people.admin(port);
    UUID priya = addAccount(PRIYA);
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, last_step, created_at) VALUES (?, ?, 1, ?)",
        admin.id(),
        new byte[] {(byte) 0xde, (byte) 0xad, (byte) 0xbe, (byte) 0xef},
        Timestamp.from(CLOCK.instant()));
    assertThat(admin.browser().put(status(priya), Map.of("status", "DISABLED")).status()).isEqualTo(204);
    awaitListeners();

    JsonNode file = export(admin.browser());

    assertThat(file.path("account").path("kind").asString()).isEqualTo("admin");
    assertThat(file.path("account").path("appForCodesSince").asString())
        .isEqualTo(CLOCK.instant().toString());
    assertThat(history(file)).contains("USER_DISABLED by you about another account");
    Logs.assertNeverMention(JSON.writeValueAsString(file), priya.toString(), PRIYA, "deadbeef", "3q2+7w==");
  }

  @Test
  void anAccountWithNothingYetGetsEveryPartEmpty() {
    addAccount(PRIYA);

    JsonNode file = export(signedIn(PRIYA));

    assertThat(file.propertyNames()).containsExactlyElementsOf(PARTS);
    assertThat(file.path("account").path("name").isNull()).isTrue();
    assertThat(file.path("addresses")).isEmpty();
    assertThat(file.path("devicesSignedIn")).hasSize(1);
    assertThat(file.path("linksForANewPassword")).isEmpty();
    assertThat(file.path("agreements")).isEmpty();
    assertThat(file.path("earlierCopies")).isEmpty();
    assertThat(file.path("cart").isNull()).isTrue();
    assertThat(file.path("wishlist")).isEmpty();
    assertThat(file.path("orders")).isEmpty();
    assertThat(file.path("paymentMessages")).isEmpty();
    assertThat(file.path("cashPaybacks")).as("#402").isEmpty();
    assertThat(file.path("invoices")).isEmpty();
    assertThat(file.path("creditNotes")).isEmpty();
    assertThat(file.path("deliveryChallans")).as("#435").isEmpty();
    assertThat(file.path("shipments")).isEmpty();
    assertThat(file.path("reviews")).isEmpty();
    assertThat(file.path("emailsStopped").isNull()).isTrue();
    assertThat(file.path("sharedWith")).hasSize(1);
  }

  @Test
  void anAccountMadeWithGoogleHasNoPassword() {
    Browser browser = browser();
    withGoogle(browser, "31769150350006150715113082368", RAHUL);

    JsonNode file = export(browser);

    assertThat(file.path("account").path("signsInWithPassword").asBoolean()).isFalse();
    assertThat(file.path("account").path("signsInWithGoogle").asBoolean()).isTrue();
    assertThat(texts(file.path("sharedWith"), "company")).contains("Google");
    assertThat(texts(file.path("sharedWith"), "whatItGets")).last().asString().endsWith("that you use " + OurShop.NAME + ".");
    assertThat(file.path("about").asString()).startsWith("A copy of the personal data that " + OurShop.NAME + " keeps");
  }

  @Test
  void nobodyGetsACopyWithoutASessionOrFromAnotherWebsite() {
    addAccount(PRIYA);
    Browser signedIn = signedIn(PRIYA);

    Answer stranger = browser().post(EXPORT, Map.of());
    Answer elsewhere = browser().with(signedIn.session()).withoutCsrfCookie().post(EXPORT, Map.of());
    Answer byGet = signedIn.get(EXPORT);

    assertThat(stranger.status()).isEqualTo(401);
    assertThat(stranger.code()).isEqualTo("unauthenticated");
    assertThat(elsewhere.status()).isEqualTo(403);
    assertThat(elsewhere.code()).isEqualTo("csrf_invalid");
    assertThat(byGet.status()).isEqualTo(405);
    assertThat(database.queryForObject("SELECT count(*) FROM identity.data_requests", Integer.class))
        .isZero();
  }

  @Test
  void fiveCopiesADayInIndiaAndTheSixthIsRefused() {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    Instant now = CLOCK.instant();
    Instant today = now.atZone(INDIA).toLocalDate().atStartOfDay(INDIA).toInstant();
    // Yesterday's do not count, and neither do the ones that failed.
    for (int i = 0; i < 5; i++) {
      request(priya, today.minusSeconds(1), "DONE");
      request(priya, today, "FAILED");
    }
    // One that never finished counts, because the shop cannot tell whether a file left it.
    request(priya, today, "STARTED");
    for (int i = 0; i < 4; i++) {
      assertThat(browser.post(EXPORT, Map.of()).status()).isEqualTo(200);
    }

    Answer sixth = browser.post(EXPORT, Map.of());

    assertThat(sixth.status()).as(sixth.body()).isEqualTo(429);
    assertThat(sixth.code()).isEqualTo("too_many_exports");
    assertThat(sixth.retryAfter()).isNull();
    assertThat(sixth.body()).doesNotContain(PRIYA, priya.toString());
    assertThat(countOf(priya, "DONE")).isEqualTo(5 + 4);
    awaitListeners();
    assertThat(INBOX).filteredOn(sent -> sent.key().startsWith("identity.data_exported/")).hasSize(4);

    addAccount(RAHUL);
    assertThat(signedIn(RAHUL).post(EXPORT, Map.of()).status()).as("each account has its own five").isEqualTo(200);

    Instant tomorrow = today.plus(Duration.ofDays(1));
    CLOCK.advance(Duration.between(now, tomorrow).minusSeconds(1));
    assertThat(browser.post(EXPORT, Map.of()).status()).as("the last second of the day").isEqualTo(429);
    CLOCK.advance(Duration.ofSeconds(1));
    assertThat(browser.post(EXPORT, Map.of()).status()).as("the next day in India").isEqualTo(200);
  }

  @Test
  void aCopyThatFailedIsWrittenDownAndDoesNotCount() {
    UUID priya = addAccount(PRIYA);
    UserId user = new UserId(priya);

    for (int i = 0; i < 5; i++) {
      exports.fail(user, exports.begin(user));
    }

    assertThat(countOf(priya, "FAILED")).isEqualTo(5);
    JsonNode file = export(signedIn(PRIYA));
    assertThat(texts(file.path("earlierCopies"), "outcome")).containsOnly("failed").hasSize(5);
    assertThat(file.path("earlierCopies")).allSatisfy(copy -> assertThat(copy.path("answeredAt").isNull()).isFalse());
    awaitListeners();
    assertThat(INBOX).filteredOn(sent -> sent.key().startsWith("identity.data_exported/")).hasSize(1);
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM audit.audit_log WHERE action = 'USER_DATA_EXPORTED' AND subject = ?",
                Integer.class,
                priya.toString()))
        .isEqualTo(1);
  }

  @Test
  void aRequestIsAnsweredOnceAndOnlyForItsOwnAccount() {
    UserId priya = new UserId(addAccount(PRIYA));
    UserId rahul = new UserId(addAccount(RAHUL));
    UUID request = exports.begin(priya);

    assertThatThrownBy(() -> exports.finish(rahul, request)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> exports.fail(rahul, request)).isInstanceOf(IllegalStateException.class);
    assertThat(countOf(priya.value(), "STARTED")).isEqualTo(1);
    exports.finish(priya, request);
    assertThatThrownBy(() -> exports.fail(priya, request)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> exports.finish(priya, request)).isInstanceOf(IllegalStateException.class);

    assertThat(countOf(priya.value(), "DONE")).isEqualTo(1);
    awaitListeners();
    assertThat(INBOX).filteredOn(sent -> sent.key().startsWith("identity.data_exported/")).hasSize(1);
  }

  @Test
  void theAccountsPartSaysWhetherItIsOpenAndWhetherItsAppWasFinished() {
    UUID priya = addAccount(PRIYA);
    UserId user = new UserId(priya);
    database.update("UPDATE identity.users SET status = 'DISABLED', role = 'ADMIN' WHERE id = ?", priya);
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, created_at) VALUES (?, ?, ?)",
        priya,
        new byte[] {1, 2, 3},
        Timestamp.from(CLOCK.instant()));
    UUID request = exports.begin(user);

    AccountData closed = exports.accountOf(user, request);

    assertThat(closed.open()).isFalse();
    assertThat(closed.role()).isEqualTo(Role.ADMIN);
    assertThat(closed.authenticatorSince()).as("an app whose first code was never entered").isNull();
    assertThat(closed.earlierRequests()).as("the request that is being answered").isEmpty();
    database.update("UPDATE identity.authenticators SET last_step = 1 WHERE user_id = ?", priya);
    assertThat(exports.accountOf(user, request).authenticatorSince()).isEqualTo(CLOCK.instant());
    exports.fail(user, request);
  }

  @Test
  void tenAtOnceGetFiveCopies() throws Exception {
    UUID priya = addAccount(PRIYA);
    var devices = new ArrayList<Browser>();
    for (int i = 0; i < 10; i++) {
      devices.add(new Browser(port).with(sessions.start(new UserId(priya), null, false).value()));
    }
    var start = new CyclicBarrier(devices.size());
    var answers = new ArrayList<Integer>();

    try (var all = Executors.newFixedThreadPool(devices.size())) {
      List<Future<Answer>> running =
          devices.stream()
              .map(
                  device ->
                      all.submit(
                          () -> {
                            start.await();
                            return device.post(EXPORT, Map.of());
                          }))
              .toList();
      for (Future<Answer> answer : running) {
        answers.add(answer.get().status());
      }
    }

    assertThat(answers).filteredOn(status -> status == 200).hasSize(5);
    assertThat(answers).filteredOn(status -> status == 429).hasSize(5);
    assertThat(countOf(priya, "DONE")).isEqualTo(5);
    assertThat(countOf(priya, "STARTED")).isZero();
  }

  @Test
  void theBrowserKeepsNoCopy() {
    addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);

    export(browser);

    assertThat(browser.headerOfLastAnswer("Cache-Control")).singleElement().asString().contains("no-store");
    assertThat(browser.headerOfLastAnswer("Content-Type"))
        .singleElement()
        .asString()
        .startsWith("application/json");
  }

  // Helpers.

  /** Signed in on a device of their own, with an address of every kind, a cart, a wish, choices and a link. */
  private Shopper everything(
      UUID id,
      String email,
      Map<String, Object> home,
      String device,
      String sku,
      String wish,
      String stopped) {
    Browser browser = browser().calling(device);
    assertThat(signIn(browser, email, PASSWORD).status()).isEqualTo(204);
    String name = (String) home.get("name");
    assertThat(browser.put("/api/v1/me/name", Map.of("name", name)).status()).isEqualTo(204);
    assertThat(browser.post("/api/v1/me/addresses", home).status()).isEqualTo(201);
    CLOCK.advance(Duration.ofSeconds(1));
    var second = new HashMap<>(home);
    second.put("line1", "A second home of " + name);
    assertThat(browser.post("/api/v1/me/addresses", second).status()).isEqualTo(201);
    assertThat(browser.put("/api/v1/me/consents/marketing-emails", Map.of("given", true)).status())
        .isBetween(200, 204);
    database.update(
        "INSERT INTO identity.consents (user_id, purpose, policy_version, granted_at)"
            + " VALUES (?, 'TERMS_AND_PRIVACY', 'draft', ?)",
        id,
        Timestamp.from(CLOCK.instant()));
    Answer added = browser.post(ITEMS, Map.of("sku", sku, "quantity", 2));
    assertThat(added.status()).as(added.body()).isEqualTo(200);
    Answer wished = browser.post("/api/v1/wishlist/items", Map.of("product", wish));
    assertThat(wished.status()).as(wished.body()).isEqualTo(200);
    assertThat(browser().post("/api/v1/auth/password-reset/request", Map.of("email", email)).status())
        .isBetween(200, 204);
    database.update(
        "INSERT INTO notification.email_suppressions (email, reason, created_at) VALUES (?, ?, now())",
        email,
        stopped);
    awaitListeners();
    String link =
        INBOX.stream()
            .filter(sent -> sent.to().equals(email) && sent.secret() != null)
            .map(Sent::secret)
            .findFirst()
            .orElseThrow();
    var secrets = new ArrayList<>(List.of(PASSWORD, browser.session(), link));
    secrets.add(database.queryForObject("SELECT password_hash FROM identity.users WHERE id = ?", String.class, id));
    for (String table : List.of("identity.user_sessions", "identity.password_resets")) {
      secrets.addAll(
          database.queryForList(
              "SELECT encode(token_hash, 'hex') FROM " + table + " WHERE user_id = ?", String.class, id));
      secrets.addAll(
          database.queryForList(
              "SELECT encode(token_hash, 'base64') FROM " + table + " WHERE user_id = ?", String.class, id));
    }
    String order = ordered(id, home, sku);
    var personal =
        List.of(
            id.toString(),
            email,
            name,
            (String) home.get("phone"),
            (String) home.get("line1"),
            (String) home.get("landmark"),
            (String) home.get("city"),
            (String) home.get("pincode"),
            sku,
            wish,
            order);
    return new Shopper(id, browser, personal, secrets);
  }

  /**
   * An order of two of the version at Rs 29,999, to the address as it is, paid in cash, with the first row of its
   * history. Written as the order service saves one, because placing it is #133's own tests' and would empty the cart
   * that this test needs.
   *
   * @return its number
   */
  private String ordered(UUID shopper, Map<String, Object> home, String sku) {
    // One transaction, as the database checks the order, its line and the first row of its history together.
    return new TransactionTemplate(transactions).execute(transaction -> placed(shopper, home, sku));
  }

  private String placed(UUID shopper, Map<String, Object> home, String sku) {
    String number = database.queryForObject(
        """
        WITH saved AS (
            INSERT INTO orders.orders (
                id, number, user_id, status, payment_method, payment_status, reservation_id, units,
                goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
                delivery_sgst_paise, delivery_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise,
                supply, place_of_supply, shop_state, deliver_to, phone, line1, line2, landmark, city, state, pincode,
                district, fewest_days, most_days, placed_at)
            VALUES (gen_random_uuid(), 'PK2612-' || lpad(nextval('orders.order_numbers')::text, 5, '0'), ?,
                    'CONFIRMED', 'CASH_ON_DELIVERY', 'COD_PENDING', gen_random_uuid(), 2, 5999800, 0, 0, 0, 0, 0, 0,
                    5999800, 5084576, 0, 0, 915224, 'BETWEEN_STATES', ?, 'UTTAR_PRADESH', ?, ?, ?, ?, ?, ?, ?, ?,
                    'A district', 2, 4, ?)
            RETURNING id, number
        ), line AS (
            INSERT INTO orders.order_items (
                order_id, position, sku_id, slug, name, brand, choices, picture, hsn_code, gst_rate_bps, mrp_paise,
                unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
                igst_paise)
            SELECT id, 1, ?::uuid, 'galaxy-a56', 'Galaxy A56', 'Samsung', 'Black', NULL, '8517', 1800, 3499900,
                   2999900, 2, 5999800, 0, 5084576, 0, 0, 915224
              FROM saved
        )
        SELECT number FROM saved
        """,
        String.class,
        shopper,
        home.get("state"),
        home.get("name"),
        home.get("phone"),
        home.get("line1"),
        home.get("line2"),
        home.get("landmark"),
        home.get("city"),
        home.get("state"),
        home.get("pincode"),
        Timestamp.from(CLOCK.instant()),
        sku);
    database.update(
        """
        INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
        SELECT id, NULL, status, 'SHOPPER', user_id, placed_at FROM orders.orders WHERE number = ?
        """,
        number);
    return number;
  }

  /** Everything the other one has, and every secret of this one. */
  private static String[] everyValue(
      Shopper other, List<String> moreOfTheOther, List<String> admins, List<String> secrets) {
    return Stream.of(other.personal(), other.secrets(), moreOfTheOther, admins, secrets)
        .flatMap(List::stream)
        .toArray(String[]::new);
  }

  private static JsonNode export(Browser browser) {
    Answer answer = browser.post(EXPORT, Map.of());
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Each entry as text such as {@code USER_ENABLED by an admin about your account}. */
  private static List<String> history(JsonNode file) {
    var entries = new ArrayList<String>();
    file.path("history")
        .forEach(
            entry ->
                entries.add(
                    entry.path("what").asString()
                        + " by "
                        + entry.path("by").asString()
                        + " about "
                        + entry.path("about").asString("nothing")));
    return entries;
  }

  private static List<String> texts(JsonNode list, String field) {
    var texts = new ArrayList<String>();
    list.forEach(item -> texts.add(item.path(field).asString()));
    return texts;
  }

  private static String status(UUID account) {
    return "/api/v1/admin/users/" + account + "/status";
  }

  private String emailOf(UUID account) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, account);
  }

  /** One of Razorpay's messages about a payment of this Razorpay order, as payment keeps one (#140). */
  private String message(String event, String payment, String razorpayOrder, String upi) {
    String body =
        "{\"entity\":\"event\",\"event\":\""
            + event
            + "\",\"payload\":{\"payment\":{\"entity\":{\"id\":\""
            + payment
            + "\",\"order_id\":\""
            + razorpayOrder
            + "\",\"vpa\":\""
            + upi
            + "\"}}}}";
    database.update(
        """
        INSERT INTO payment.payment_events
               (razorpay_event_id, event, body, razorpay_payment_id, razorpay_order_id, received_at, outcome, handled_at)
        VALUES (?, ?, ?, ?, ?, now(), 'SETTLED', now())
        """,
        "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14),
        event,
        body.getBytes(StandardCharsets.UTF_8),
        payment,
        razorpayOrder);
    return body;
  }

  /** An attempt to pay the order that Razorpay created, as payment writes one. */
  private void attempted(UUID order, long amount, String razorpayOrder) {
    database.update(
        "INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at) VALUES (?, ?, 'INR', now())",
        order,
        amount);
    database.update(
        """
        INSERT INTO payment.payments (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
        VALUES (?, 1, gen_random_uuid(), ?, 'INR', 'CREATING', now())
        """,
        order,
        amount);
    database.update(
        "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = ?, ended_at = now() WHERE order_id = ?",
        razorpayOrder,
        order);
  }

  /** What the shipping asks for an order of this test (#149): one line of two phones, to another state. */
  private IssueInvoice invoiceOf(UUID order) {
    Map<String, Object> row = database.queryForMap("SELECT * FROM orders.orders WHERE id = ?", order);
    var total = new Money((long) row.get("total_paise"));
    var taxable = new Money((long) row.get("taxable_paise"));
    var igst = new Money((long) row.get("igst_paise"));
    var phones =
        new IssueInvoice.Line(
            IssueInvoice.Kind.GOODS,
            new IssueInvoice.Product("Galaxy A56", "Samsung", "Black", "8517"),
            1800,
            new Money(2_999_900),
            2,
            total,
            Money.ZERO,
            taxable,
            Money.ZERO,
            Money.ZERO,
            igst);
    IndianState state = IndianState.valueOf((String) row.get("state"));
    return new IssueInvoice(
        new OrderId(order),
        (String) row.get("number"),
        Instant.parse("2026-12-24T10:30:00Z"),
        IssueInvoice.Payment.ONLINE,
        new IssueInvoice.Buyer(
            (String) row.get("deliver_to"),
            (String) row.get("line1"),
            (String) row.get("line2"),
            (String) row.get("city"),
            state,
            (String) row.get("pincode")),
        IndianState.UTTAR_PRADESH,
        state,
        List.of(phones),
        Money.ZERO,
        total,
        taxable,
        Money.ZERO,
        Money.ZERO,
        igst);
  }

  private long totalOf(UUID order) {
    return database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order);
  }

  /** A review of what the account received, written into review's tables as review writes it. Null: it waits. */
  private void reviewed(
      UUID account, UUID order, String sku, String product, String title, String shownAs, Instant publishedAt) {
    database.update(
        """
        INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
        VALUES (?, ?::uuid, ?, ?::uuid, 'Black', ?)
        """,
        order,
        sku,
        account,
        product,
        Timestamp.from(CLOCK.instant()));
    database.update(
        """
        INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                    written_at, changed_at, published_at, decided_at, decided_by)
        VALUES (?, ?::uuid, ?, ?::uuid, 4, ?, E'Written by hand.\\nIn two lines.', ?, ?, ?, ?, ?, ?, ?)
        """,
        account,
        product,
        order,
        sku,
        title,
        shownAs,
        publishedAt == null ? "PENDING" : "PUBLISHED",
        Timestamp.from(CLOCK.instant()),
        Timestamp.from(CLOCK.instant()),
        publishedAt == null ? null : Timestamp.from(publishedAt),
        publishedAt == null ? null : Timestamp.from(publishedAt),
        publishedAt == null ? null : UUID.randomUUID());
  }

  private void request(UUID account, Instant asked, String status) {
    database.update(
        """
        INSERT INTO identity.data_requests (user_id, kind, status, asked_at, answered_at)
        VALUES (?, 'EXPORT', ?, ?, CASE WHEN ? = 'STARTED' THEN NULL ELSE ?::timestamptz END)
        """,
        account,
        status,
        Timestamp.from(asked),
        status,
        Timestamp.from(asked));
  }

  private int countOf(UUID account, String status) {
    return database.queryForObject(
        "SELECT count(*) FROM identity.data_requests WHERE user_id = ? AND status = ?",
        Integer.class,
        account,
        status);
  }
}
