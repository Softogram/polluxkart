package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.EwayBillShippingTest.spaced;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.assertPacked;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.ShippingReplacements.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * An admin ships the replacement of a returned order worth Rs 50,000 or more only with the number of its e-way bill
 * (#431), as a sale, over the address of the admin's page of the order, with orders placed through the checkout, paid
 * online, shipped with a real invoice, delivered, asked to return and accepted with a replacement. The ids are those of
 * docs/design/test/issue-431-e-way-bills.md.
 */
@IntegrationTest
class EwayBillReplacementTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private ShippingReplacements shipping;
  private Accepting accepting;
  private Cancelling cancelling;
  private Shopper shopper;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    shipping = new ShippingReplacements(shop, people, port);
    accepting = shipping.accepting;
    cancelling = shipping.cancelling;
    shopper = cancelling.shopper();
  }

  @AfterEach
  void asANewShopHasIt() {
    shipping.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * R1: the replacement of three phones is refused without an e-way bill, with no request, no challan and no parcel;
   * with one it leaves, and the admin's answer names it.
   */
  @Test
  void aReplacementAboveTheLimitLeavesOnlyWithItsEwayBill() {
    Placed order = dueWithThreePhones();
    Facts before = shipping.factsOf(order);
    String tracking = "AGAIN-R1-" + order.number();

    assertRefused(shipping.ship(order, tracking, UUID.randomUUID()), 400, "eway_bill_needed");
    assertThat(shipping.factsOf(order)).isEqualTo(before);

    String ewayBill = TypedEwayBills.next();
    ShippingReplacements.assertShipped(shipping.ship(order, tracking, spaced(ewayBill), UUID.randomUUID()), order);

    Facts after = shipping.factsOf(order);
    assertThat(after.status()).isEqualTo("REPLACEMENT_SHIPPED");
    assertThat(after.challans()).hasSize(1);
    assertThat(after.parcels()).hasSize(2);
    assertThat(requestedEwayBillOf(order)).isEqualTo(ewayBill);
    JsonNode read = shipping.adminRead(order);
    assertThat(read.required("replacementShipRequest").required("ewayBillNumber").asString()).isEqualTo(ewayBill);
    assertThat(read.required("shipRequest").required("ewayBillNumber").asString())
        .as("the sale's own")
        .isNotEqualTo(ewayBill);
    assertThat(read.required("consignment").isNull()).as("nothing more to ship").isTrue();
  }

  /**
   * R2: a replacement whose challan is worth less than Rs 50,000, and whose goods sold for Rs 55,000 with their GST,
   * needs one, and the admin's answer counts the goods with GST; a replacement of one phone below the limit does not.
   */
  @Test
  void theGoodsOfAReplacementCountWithTheirGst() {
    Placed order = dueOf(cancelling.phoneAt(5_500_000));
    JsonNode due = shipping.adminRead(order).required("consignment");
    assertThat(due.required("valuePaise").asLong()).isEqualTo(5_500_000L);
    assertThat(due.required("ewayBillNeeded").asBoolean()).isTrue();

    assertRefused(shipping.ship(order, "AGAIN-R2-" + order.number(), UUID.randomUUID()), 400, "eway_bill_needed");
    ShippingReplacements.assertShipped(
        shipping.ship(order, "AGAIN-R2-" + order.number(), TypedEwayBills.next(), UUID.randomUUID()), order);
    assertThat(
            database.queryForObject(
                """
                SELECT c.taxable_paise FROM invoice.challans c JOIN invoice.invoices i ON i.id = c.invoice_id
                 WHERE i.order_id = ?
                """,
                Long.class,
                order.id().value()))
        .as("the challan's own value, without GST")
        .isLessThan(5_000_000L);

    Placed small = shipping.dueAndPaid(shopper).order();
    JsonNode below = shipping.adminRead(small).required("consignment");
    assertThat(below.required("valuePaise").asLong()).isEqualTo(2_999_900L);
    assertThat(below.required("ewayBillNeeded").asBoolean()).isFalse();
    ShippingReplacements.assertShipped(shipping.ship(small, "AGAIN-R2-" + small.number(), UUID.randomUUID()), small);
    assertThat(requestedEwayBillOf(small)).isNull();
  }

  /** R3: the number of the order's own sale, or of another order's replacement, is used. */
  @Test
  void aReplacementNeedsANumberOfItsOwn() {
    Placed order = dueWithThreePhones();
    String sales =
        database.queryForObject(
            "SELECT eway_bill_number FROM orders.ship_requests WHERE order_id = ?", String.class, order.id().value());
    Placed other = dueWithThreePhones();
    String others = TypedEwayBills.next();
    ShippingReplacements.assertShipped(
        shipping.ship(other, "AGAIN-R3-" + other.number(), others, UUID.randomUUID()), other);
    Facts before = shipping.factsOf(order);

    assertRefused(
        shipping.ship(order, "AGAIN-R3-" + order.number(), sales, UUID.randomUUID()), 409, "eway_bill_number_used");
    assertRefused(
        shipping.ship(order, "AGAIN-R3-" + order.number(), others, UUID.randomUUID()), 409, "eway_bill_number_used");
    assertThat(shipping.factsOf(order)).isEqualTo(before);
  }

  /** R4: a shipping of the replacement that stopped after its request finishes with the same number, and no other. */
  @Test
  void theSameNumberFinishesAStoppedShippingOfTheReplacement() {
    Placed order = dueWithThreePhones();
    String tracking = "AGAIN-R4-" + order.number();
    String ewayBill = TypedEwayBills.next();
    ReplacementShipRequestRows.write(
        database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(shipping.courier), tracking, ewayBill);
    Facts stopped = shipping.factsOf(order);

    assertRefused(shipping.ship(order, tracking, TypedEwayBills.next(), UUID.randomUUID()), 409, "order_being_shipped");
    assertRefused(shipping.ship(order, tracking, UUID.randomUUID()), 409, "order_being_shipped");
    assertThat(shipping.factsOf(order)).isEqualTo(stopped);

    ShippingReplacements.assertShipped(shipping.ship(order, tracking, ewayBill, UUID.randomUUID()), order);
    assertThat(shipping.factsOf(order).challans()).hasSize(1);
    assertThat(requestedEwayBillOf(order)).isEqualTo(ewayBill);
  }

  /**
   * R5: an order of a phone at Rs 49,500 with a delivery fee of Rs 1,000 is worth Rs 50,500 and needs an e-way bill; its
   * replacement is worth its goods alone, and needs none: the fee travels only with the sale.
   */
  @Test
  void theReplacementCountsItsGoodsAndNotTheDeliveryFee() {
    database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 100000, free_from_paise = NULL");
    try {
      Delivering delivering = accepting.delivering;
      Placed order = cancelling.paid(shopper, cancelling.phoneAt(4_950_000), 1).order();
      assertPacked(delivering.shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
      JsonNode sale = shipping.adminRead(order).required("consignment");
      assertThat(sale.required("valuePaise").asLong()).isEqualTo(5_050_000L);
      assertThat(sale.required("ewayBillNeeded").asBoolean()).isTrue();
      String tracking = "AWB-R5-" + order.number();
      assertRefused(
          delivering.shipping.ship(order, delivering.courier, tracking, null, UUID.randomUUID()),
          400,
          "eway_bill_needed");
      Shipping.assertShipped(
          delivering.shipping.ship(order, delivering.courier, tracking, TypedEwayBills.next(), UUID.randomUUID()),
          order);
      Delivering.assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);
      accepting.ask(order);
      Replacing.assertReplaced(shipping.replacing.allBack(order, UUID.randomUUID()), order);
      cancelling.paying.awaitListeners();

      JsonNode due = shipping.adminRead(order).required("consignment");
      assertThat(due.required("valuePaise").asLong()).isEqualTo(4_950_000L);
      assertThat(due.required("ewayBillNeeded").asBoolean()).isFalse();
      ShippingReplacements.assertShipped(shipping.ship(order, "AGAIN-R5-" + order.number(), UUID.randomUUID()), order);
      assertThat(requestedEwayBillOf(order)).isNull();
    } finally {
      database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 0, free_from_paise = NULL");
    }
  }

  /** R6: a number of other than twelve digits is refused before anything is written, also for a replacement. */
  @Test
  void aReplacementsNumberIsTwelveDigits() {
    Placed order = dueWithThreePhones();
    Facts before = shipping.factsOf(order);

    for (String wrong : new String[] {"43100000001", "4310000000012", "43100000000A"}) {
      assertRefused(
          shipping.ship(order, "AGAIN-R6-" + order.number(), wrong, UUID.randomUUID()),
          400,
          "eway_bill_number_invalid");
    }
    assertThat(shipping.factsOf(order)).isEqualTo(before);
  }

  /** A delivered order of two black phones and a blue one, Rs 91,997, accepted back with a replacement of each. */
  private Placed dueWithThreePhones() {
    Placed order = accepting.askedWithTwoLines(shopper).order();
    Replacing.assertReplaced(shipping.replacing.allBack(order, UUID.randomUUID()), order);
    cancelling.paying.awaitListeners();
    return order;
  }

  /** A delivered order of one unit of this version, paid online, shipped with an e-way bill, accepted back the same. */
  private Placed dueOf(String version) {
    Delivering delivering = accepting.delivering;
    Placed order = cancelling.paid(shopper, version, 1).order();
    assertPacked(delivering.shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    Shipping.assertShipped(
        delivering.shipping.ship(
            order, delivering.courier, "AWB-" + order.number(), TypedEwayBills.next(), UUID.randomUUID()),
        order);
    Delivering.assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);
    accepting.ask(order);
    Replacing.assertReplaced(shipping.replacing.allBack(order, UUID.randomUUID()), order);
    cancelling.paying.awaitListeners();
    return order;
  }

  private @Nullable String requestedEwayBillOf(Placed order) {
    return database.queryForObject(
        "SELECT eway_bill_number FROM orders.replacement_ship_requests WHERE order_id = ?",
        String.class,
        order.id().value());
  }
}
