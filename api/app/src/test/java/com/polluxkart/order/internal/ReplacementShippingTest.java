package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.append;
import static com.polluxkart.order.internal.ShippingReplacements.assertDelivered;
import static com.polluxkart.order.internal.ShippingReplacements.assertShipped;
import static com.polluxkart.order.internal.ShippingReplacements.shopperRead;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People.Person;
import com.polluxkart.People;
import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.ShippingReplacements.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An admin ships the replacement of a returned order (#435), over the address of the admin's page of the order, with
 * orders placed through the checkout, shipped with a real invoice and a consumed reservation, delivered, asked to
 * return and accepted with a replacement. What follows the move, the email, runs after it, so every check of it waits
 * for the listeners. The ids are those of docs/design/test/issue-435-ship-replacement.md.
 */
@IntegrationTest
class ReplacementShippingTest {

  private static final JsonMapper JSON = new JsonMapper();

  private static final List<String> DUE_ONLINE =
      List.of(
          "- PENDING_PAYMENT SHOPPER",
          "PENDING_PAYMENT CONFIRMED SYSTEM",
          "CONFIRMED PACKED ADMIN",
          "PACKED SHIPPED ADMIN",
          "SHIPPED DELIVERED ADMIN",
          "DELIVERED RETURN_REQUESTED ADMIN",
          "RETURN_REQUESTED REPLACEMENT_DUE ADMIN");

  private static final List<String> DUE_IN_CASH =
      List.of(
          "- CONFIRMED SHOPPER",
          "CONFIRMED PACKED ADMIN",
          "PACKED SHIPPED ADMIN",
          "SHIPPED DELIVERED ADMIN",
          "DELIVERED RETURN_REQUESTED ADMIN",
          "RETURN_REQUESTED REPLACEMENT_DUE ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private AccountDeletionApi accounts;

  private ShippingReplacements shipping;
  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    shipping = new ShippingReplacements(shop, people, port);
    accepting = shipping.accepting;
    cancelling = shipping.cancelling;
    shopper = cancelling.shopper();
    admin = shipping.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    TaxSettingsPage.complete(admin.browser());
    shipping.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * S1: the replacement of an order paid online leaves: one challan, its parcel beside the sale's, which stays
   * delivered, its units sold once, one move by the admin with the request's key, and one email with the link and the
   * challan's number. No refund, no credit note and no second invoice, and the payment stays captured.
   */
  @Test
  void aReplacementLeavesWithItsChallanAndItsUnitsLeaveOnce() {
    Paid paid = shipping.dueAndPaid(shopper);
    Placed order = paid.order();
    String sku = cancelling.sku();
    int onHand = accepting.onHand(sku);
    int held = cancelling.held();
    String invoice = shipping.adminRead(order).required("invoiceNumber").asString();
    String tracking = "AGAIN-" + order.number();
    UUID key = UUID.randomUUID();

    JsonNode shipped = assertShipped(shipping.ship(order, tracking, key), order);

    String challan = shipped.required("challanNumber").asString();
    assertThat(shipping.factsOf(order))
        .isEqualTo(
            new Facts(
                "REPLACEMENT_SHIPPED",
                "CAPTURED",
                append(DUE_ONLINE, "REPLACEMENT_DUE REPLACEMENT_SHIPPED ADMIN"),
                List.of("AWB-" + order.number() + " DELIVERED", tracking + " IN_TRANSIT"),
                List.of(challan),
                1,
                0,
                List.of("RETURNED", "CONSUMED"),
                List.of(tracking),
                1,
                0));
    assertThat(accepting.onHand(sku)).as("the replacement left the shelf").isEqualTo(onHand - 1);
    assertThat(cancelling.held()).as("and is held no more").isEqualTo(held - 1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).isEmpty();
    Map<String, Object> row =
        database.queryForMap(
            "SELECT actor_id, move_key, at FROM orders.order_status_history"
                + " WHERE order_id = ? AND to_status = 'REPLACEMENT_SHIPPED'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(row.get("move_key")).isEqualTo(key);
    assertThat(((Timestamp) row.get("at")).toInstant())
        .isEqualTo(Instant.parse(shipped.required("shippedAt").asString()));
    JsonNode parcel = shipped.required("shipment");
    assertThat(parcel.required("trackingNumber").asString()).isEqualTo(tracking);
    assertThat(parcel.required("trackingLink").asString()).isEqualTo("https://courier.example/track/" + tracking);

    JsonNode read = shipping.adminRead(order);
    assertThat(read.required("status").asString()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(read.required("allowedMoves").valueStream().map(JsonNode::asString).toList())
        .containsExactly("REPLACED");
    assertThat(read.required("invoiceNumber").asString()).isEqualTo(invoice);
    assertThat(read.required("challanNumber").asString()).isEqualTo(challan);
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo("AWB-" + order.number());
    assertThat(read.required("replacementShipment").required("trackingNumber").asString()).isEqualTo(tracking);
    assertThat(read.required("replacementShipRequest").required("courierId").asString()).isEqualTo(shipping.courier);
    assertThat(read.required("replacementShipRequest").required("askedBy").asString()).isEqualTo(admin.id().toString());
    assertThat(read.required("returned").size()).as("what came back stays shown").isOne();

    OutgoingEmail email = shipping.shippedEmailOf(order);
    assertThat(email.subject()).isEqualTo("Your replacement for order " + order.number() + " is on its way");
    assertThat(email.text())
        .contains(tracking, "https://courier.example/track/" + tracking, challan, "there is nothing to pay")
        .doesNotContain("ready for the courier");
  }

  /** S2: the same in cash: the cash stays collected, nothing is asked of the shopper, and then it is delivered. */
  @Test
  void aReplacementOfAnOrderInCashKeepsItsCashCollected() {
    Placed order = shipping.dueInCash(shopper);

    shipping.shipped(order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
    assertThat(facts.moves()).isEqualTo(append(DUE_IN_CASH, "REPLACEMENT_DUE REPLACEMENT_SHIPPED ADMIN"));
    assertThat(facts.challans()).hasSize(1);
    assertThat(shipping.shippedEmailOf(order).text()).contains("there is nothing to pay").doesNotContain("in cash");
    assertThat(shipping.adminRead(order).required("cashCollection").required("collectedBy").asString())
        .isEqualTo(admin.id().toString());

    assertDelivered(shipping.deliver(order, UUID.randomUUID()), order);

    Facts delivered = shipping.factsOf(order);
    assertThat(delivered.status()).isEqualTo("REPLACED");
    assertThat(delivered.payment()).isEqualTo("COD_COLLECTED");
    assertThat(delivered.creditNotes()).isZero();
  }

  /**
   * S3: the same key again answers the same, and another key with the same parcel finishes nothing more: one challan,
   * one parcel of the replacement, one consume, one move and one email.
   */
  @Test
  void theSamePressAgainShipsNothingMore() {
    Placed order = shipping.dueAndPaid(shopper).order();
    String sku = cancelling.sku();
    String tracking = "AGAIN-" + order.number();
    UUID key = UUID.randomUUID();
    JsonNode first = assertShipped(shipping.ship(order, tracking, key), order);
    Facts after = shipping.factsOf(order);
    int onHand = accepting.onHand(sku);

    JsonNode again = assertShipped(shipping.ship(order, tracking, key), order);
    JsonNode otherKey = assertShipped(shipping.ship(order, " " + tracking + " ", UUID.randomUUID()), order);

    assertThat(again).isEqualTo(first);
    assertThat(otherKey).isEqualTo(first);
    assertThat(shipping.factsOf(order)).isEqualTo(after);
    // Another parcel once the replacement left: with the key that shipped it, and with a new one.
    assertRefused(shipping.ship(order, "OTHER-" + order.number(), key), 400, "move_key_reused");
    assertRefused(shipping.ship(order, "OTHER-" + order.number(), UUID.randomUUID()), 409, "order_status_changed");
    assertThat(shipping.factsOf(order)).isEqualTo(after);
    assertThat(accepting.onHand(sku)).isEqualTo(onHand);
    assertThat(cancelling.published("order.replacement_shipped_email", order)).as("one event of the move").isOne();
  }

  /**
   * S4: a status other than REPLACEMENT_DUE is refused before anything is read, and an order that is not at
   * REPLACEMENT_DUE gets no challan, no parcel and no request: delivered, asked to return, and returned with a refund.
   */
  @Test
  void anOrderWhoseReplacementIsNotDueGetsNoChallan() {
    Placed due = shipping.dueAndPaid(shopper).order();
    for (String from :
        List.of("PACKED", "SHIPPED", "DELIVERED", "RETURN_REQUESTED", "RETURNED", "REPLACEMENT_SHIPPED", "REPLACED")) {
      assertRefused(
          ShippingReplacements.ship(
              admin, due.number(), from, shipping.courier, "AGAIN-1", UUID.randomUUID().toString()),
          409,
          "illegal_transition");
    }
    Placed delivered = accepting.delivering.shippedInCash(shopper);
    Delivering.assertDelivered(accepting.delivering.deliver(delivered, UUID.randomUUID()), delivered);
    Placed asked = accepting.askedInCashCollected(shopper);
    Placed returned = accepting.askedInCashCollected(shopper);
    Accepting.assertAccepted(accepting.allBack(returned, UUID.randomUUID()), returned);
    cancelling.paying.awaitListeners();

    for (Placed order : List.of(delivered, asked, returned)) {
      assertRefused(shipping.ship(order, "AGAIN-" + order.number(), UUID.randomUUID()), 409, "order_status_changed");
      Facts facts = shipping.factsOf(order);
      assertThat(facts.challans()).as(order.number()).isEmpty();
      assertThat(facts.requests()).isEmpty();
      assertThat(facts.parcels()).hasSize(1);
      assertThat(facts.shippedEmails()).isZero();
    }
    assertThat(shipping.factsOf(due).challans()).isEmpty();
  }

  /**
   * S5: the shopper's answer names the challan and both parcels, and the shopper downloads the challan, the same file
   * as the admin's. Another shopper's order is no order, and an order with no challan has none to download.
   */
  @Test
  void theShopperSeesTheReplacementAndDownloadsItsChallan() {
    Placed order = shipping.dueAndPaid(shopper).order();
    String path = "/api/v1/orders/" + order.number() + "/delivery-challan";
    assertRefused(shopper.person().browser().get(path), 404, "challan_not_found");
    assertThat(shopperRead(shopper, order).required("challanNumber").isNull()).isTrue();
    assertThat(shopperRead(shopper, order).required("replacementShipment").isNull()).isTrue();

    String challan = shipping.shipped(order).required("challanNumber").asString();

    JsonNode read = shopperRead(shopper, order);
    assertThat(read.required("status").asString()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(read.required("challanNumber").asString()).isEqualTo(challan);
    assertThat(read.required("shipment").required("trackingNumber").asString()).isEqualTo("AWB-" + order.number());
    assertThat(read.required("replacementShipment").required("trackingNumber").asString())
        .isEqualTo("AGAIN-" + order.number());
    assertThat(read.required("returnLastDay").isNull()).as("a replacement asks for no return").isTrue();
    byte[] file = shopper.person().browser().download(path);
    assertThat(new String(file, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    assertThat(admin.browser().download("/api/v1/admin/invoices/" + challan + "/pdf")).isEqualTo(file);
    Shopper other = cancelling.shopper();
    assertRefused(other.person().browser().get(path), 404, "order_not_found");
  }

  /**
   * S6: a hidden courier, a tracking number of 41 signs, a number that no order has and incomplete tax settings are
   * each refused, and nothing is written: the order still waits for its replacement.
   */
  @Test
  void aParcelThatCannotLeaveIsRefusedBeforeAnythingIsWritten() {
    Placed order = shipping.dueAndPaid(shopper).order();
    Facts before = shipping.factsOf(order);
    String hidden = accepting.delivering.shipping.courier();
    accepting.delivering.shipping.hide(hidden);

    assertRefused(
        ShippingReplacements.ship(
            admin, order.number(), "REPLACEMENT_DUE", hidden, "AGAIN-1", UUID.randomUUID().toString()),
        409,
        "courier_hidden");
    assertRefused(shipping.ship(order, "A".repeat(41), UUID.randomUUID()), 400, "validation_failed");
    assertRefused(
        ShippingReplacements.ship(
            admin, "PK2612-99999", "REPLACEMENT_DUE", shipping.courier, "AGAIN-1", UUID.randomUUID().toString()),
        404,
        "order_not_found");
    TaxSettingsPage.asANewShopHasThem(database);
    assertRefused(shipping.ship(order, "AGAIN-1", UUID.randomUUID()), 409, "invoice_settings_incomplete");
    TaxSettingsPage.complete(admin.browser());

    assertThat(shipping.factsOf(order)).isEqualTo(before);
    assertThat(shipping.requestedStockOf(order)).isNull();
    shipping.shipped(order);
    assertThat(shipping.factsOf(order).status()).isEqualTo("REPLACEMENT_SHIPPED");
  }

  /**
   * C1: neither the shipping nor the delivery of a replacement asks for a credit note, and the database still allows
   * one after a challan, as #434 left it, for a later ticket that takes a replacement back.
   */
  @Test
  void aReplacementAsksForNoCreditNote() {
    Placed order = shipping.dueAndPaid(shopper).order();
    shipping.shipped(order);
    assertDelivered(shipping.deliver(order, UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("REPLACED");
    assertThat(facts.creditNotes()).isZero();
    assertThat(facts.invoices()).isOne();
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM pg_trigger WHERE tgrelid = 'invoice.credit_notes'::regclass"
                    + " AND tgname LIKE '%challan%'",
                Integer.class))
        .as("no rule of the credit notes refuses one after a challan")
        .isZero();
  }

  /**
   * X1 and X2: the copy of a replaced shopper's data names the challan, its order, its invoice and its moment, and both
   * parcels, delivered. Deleting the account then keeps every row of the challan as it was, and the admin still
   * downloads its file.
   */
  @Test
  void aShoppersCopyNamesTheChallanAndDeletingTheAccountKeepsIt() {
    Placed order = shipping.dueAndPaid(shopper).order();
    String challan = shipping.shipped(order).required("challanNumber").asString();
    assertDelivered(shipping.deliver(order, UUID.randomUUID()), order);
    String invoice = shipping.adminRead(order).required("invoiceNumber").asString();
    Instant issuedAt =
        database
            .queryForObject("SELECT issued_at FROM invoice.challans WHERE number = ?", Timestamp.class, challan)
            .toInstant();

    Answer copied = shopper.person().browser().post("/api/v1/me/data-export", Map.of());

    assertThat(copied.status()).as(copied.body()).isEqualTo(200);
    JsonNode file = JSON.readTree(copied.body());
    assertThat(file.path("deliveryChallans"))
        .singleElement()
        .satisfies(
            paper -> {
              assertThat(paper.propertyNames()).containsExactly("number", "order", "invoice", "issuedAt", "value");
              assertThat(paper.path("number").asString()).isEqualTo(challan);
              assertThat(paper.path("order").asString()).isEqualTo(order.number());
              assertThat(paper.path("invoice").asString()).isEqualTo(invoice);
              assertThat(Instant.parse(paper.path("issuedAt").asString())).isEqualTo(issuedAt);
              assertThat(paper.path("value").asString()).matches("\\d+\\.\\d\\d rupees");
            });
    assertThat(file.path("shipments").valueStream().map(parcel -> parcel.path("trackingNumber").asString()))
        .containsExactly("AWB-" + order.number(), "AGAIN-" + order.number());
    assertThat(file.path("shipments")).allSatisfy(parcel -> assertThat(parcel.path("deliveredAt").isNull()).isFalse());
    String rows = challanRowsOf(order);
    byte[] pdf = admin.browser().download("/api/v1/admin/invoices/" + challan + "/pdf");

    accounts.delete(shopper.id());
    cancelling.paying.awaitListeners();

    assertThat(challanRowsOf(order)).isEqualTo(rows);
    assertThat(admin.browser().download("/api/v1/admin/invoices/" + challan + "/pdf")).isEqualTo(pdf);
  }

  /** Every row of the order's challans, its lines and its file, as text. */
  private String challanRowsOf(Placed order) {
    String challans =
        "SELECT c.id FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id WHERE i.order_id = ?";
    UUID id = order.id().value();
    return String.join(
        "\n",
        database.queryForList(
            "SELECT c::text FROM invoice.challans c WHERE id IN (" + challans + ")", String.class, id))
        + String.join(
            "\n",
            database.queryForList(
                "SELECT l::text FROM invoice.challan_lines l WHERE challan_id IN (" + challans + ") ORDER BY 1",
                String.class,
                id))
        + String.join(
            "\n",
            database.queryForList(
                "SELECT p::text FROM invoice.challan_pdfs p WHERE challan_id IN (" + challans + ")", String.class, id));
  }
}
