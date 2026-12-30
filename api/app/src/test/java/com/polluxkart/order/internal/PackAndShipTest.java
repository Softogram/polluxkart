package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.append;
import static com.polluxkart.order.internal.Shipping.assertPacked;
import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Shipping.Facts;
import com.polluxkart.payment.RazorpayStandIn;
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

/**
 * An admin packs an order, and then ships it with a courier and a tracking number (#149), over the addresses of the
 * admin's page of the order, with orders placed through the checkout. What follows the move runs after it, so every
 * check of it waits for the listeners. The ids are those of docs/design/test/issue-149-pack-and-ship.md.
 */
@IntegrationTest
class PackAndShipTest {

  private static final List<String> IN_CASH = List.of("- CONFIRMED SHOPPER", "CONFIRMED PACKED ADMIN");

  private static final List<String> PAID =
      List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED PACKED ADMIN");

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;

  private Shipping shipping;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;
  private String courier;

  @BeforeEach
  void aShopperInLucknowAnAdminACourierAndCompleteTaxSettings() {
    shipping = new Shipping(shop, people, port);
    cancelling = shipping.cancelling;
    shopper = cancelling.shopper();
    admin = shipping.admin;
    courier = shipping.courier();
  }

  @AfterEach
  void asANewShopHasIt() {
    shipping.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /** P1: packing moves the order and nothing else: the units stay held, and no email goes out. */
  @Test
  void anAdminPacksAConfirmedOrder() {
    Placed order = cancelling.inCash(shopper);
    int held = cancelling.held();

    JsonNode packed = assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts).isEqualTo(new Facts("PACKED", "COMMITTED", IN_CASH, List.of(), List.of(), List.of(), 0));
    Map<String, Object> row =
        database.queryForMap(
            "SELECT id, actor_id, at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'PACKED'",
            order.id().value());
    assertThat(row.get("actor_id")).isEqualTo(admin.id());
    assertThat(Instant.parse(packed.required("packedAt").asString()))
        .isEqualTo(((java.sql.Timestamp) row.get("at")).toInstant());
    assertThat(cancelling.held()).as("its unit is still held for it").isEqualTo(held);
    assertThat(Cancelling.read(shopper, order).required("cancellable").asBoolean())
        .as("the shopper can no longer cancel it")
        .isFalse();
  }

  /** P2: an admin packs only from CONFIRMED, and the table says so before anything of the order is read. */
  @Test
  void anAdminPacksOnlyFromConfirmed() {
    Placed order = cancelling.inCash(shopper);
    Facts confirmed = shipping.factsOf(order);

    for (String from :
        List.of("PENDING_PAYMENT", "PACKED", "SHIPPED", "DELIVERED", "RTO", "RETURN_REQUESTED", "RETURNED", "CANCELLED")) {
      assertThat(
              statements.causedBy(
                  () -> assertRefused(shipping.pack(order, from, UUID.randomUUID()), 409, "illegal_transition"),
                  "orders"))
          .as("from %s, nothing of the order is read", from)
          .isZero();
    }
    assertRefused(
        Shipping.pack(admin, "PK0001-99999", "CONFIRMED", UUID.randomUUID().toString()), 404, "order_not_found");
    assertThat(shipping.factsOf(order)).isEqualTo(confirmed);
  }

  /** P3: an order that its shopper cancelled since the admin's page showed it confirmed is not packed. */
  @Test
  void anOrderThatMovedOnIsNotPacked() {
    Placed order = cancelling.inCash(shopper);
    Answer cancelled = Cancelling.cancel(shopper, order, "CONFIRMED", UUID.randomUUID());
    assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);

    assertRefused(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), 409, "order_status_changed");

    assertThat(shipping.factsOf(order).status()).isEqualTo("CANCELLED");
  }

  /** P4: the same press again, after the order was shipped, gets the first answer. */
  @Test
  void aPackRepeatedLateGetsItsFirstAnswer() {
    Placed order = cancelling.inCash(shopper);
    UUID key = UUID.randomUUID();
    JsonNode first = assertPacked(shipping.pack(order, "CONFIRMED", key), order);
    assertShipped(shipping.ship(order, courier, "AWB1001", UUID.randomUUID()), order);

    JsonNode again = assertPacked(shipping.pack(order, "CONFIRMED", key), order);

    assertThat(again).isEqualTo(first);
    assertThat(shipping.factsOf(order).moves()).isEqualTo(append(IN_CASH, "PACKED SHIPPED ADMIN"));
  }

  /**
   * S1: a packed order paid online is shipped: one invoice, one parcel, its unit sold, one move by the admin, and one
   * email with the link to follow the parcel and the invoice's number.
   */
  @Test
  void anAdminShipsAPackedOrder() {
    Paid paid = shipping.packedAndPaid(shopper);
    Placed order = paid.order();
    int held = cancelling.held();
    int onHand = shipping.onHand();

    JsonNode shipped = assertShipped(shipping.ship(order, courier, "  AWB 2002  ", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    String invoice = shipped.required("invoiceNumber").asString();
    assertThat(facts)
        .isEqualTo(
            new Facts(
                "SHIPPED",
                "CONSUMED",
                append(PAID, "PACKED SHIPPED ADMIN"),
                List.of(invoice),
                List.of(courier + " AWB 2002"),
                List.of(courier + " AWB 2002"),
                1));
    assertThat(cancelling.held()).as("its unit is no longer held").isEqualTo(held - 1);
    assertThat(shipping.onHand()).as("and has left the shop").isEqualTo(onHand - 1);
    JsonNode parcel = shipped.required("shipment");
    assertThat(parcel.required("courier").asString()).isEqualTo(shipping.nameOf(courier));
    assertThat(parcel.required("trackingNumber").asString()).isEqualTo("AWB 2002");
    assertThat(parcel.required("trackingLink").asString()).isEqualTo("https://courier.example/track/AWB%202002");
    Map<String, Object> move =
        database.queryForMap(
            "SELECT actor_id, at FROM orders.order_status_history WHERE order_id = ? AND to_status = 'SHIPPED'",
            order.id().value());
    assertThat(move.get("actor_id")).isEqualTo(admin.id());
    assertThat(Instant.parse(shipped.required("shippedAt").asString()))
        .isEqualTo(((java.sql.Timestamp) move.get("at")).toInstant());
    OutgoingEmail email = shipping.emailOf(order);
    assertThat(email.subject()).isEqualTo("Your order " + order.number() + " is on its way");
    assertThat(email.text())
        .startsWith(
            "Your order "
                + order.number()
                + " has left us with "
                + shipping.nameOf(courier)
                + ". Its tracking number is AWB 2002.\n\nFollow your parcel:\n\n"
                + "https://courier.example/track/AWB%202002\n\nYour GST invoice is "
                + invoice
                + ". You can download it on your order's page.\n\nWhat you ordered:")
        .doesNotContain("in cash");
    assertThat(email.html())
        .contains("href=\"https://courier.example/track/AWB%202002\"", ">" + invoice + "</strong>")
        .doesNotContain("in cash");
    assertThat(email.text()).as("and leads to the order's page, where the invoice is (#156)")
        .contains("/account/orders/" + order.number());
    assertThat(invoiceOf(order)).as("the invoice names the day of the order and how it was paid (#156)")
        .isEqualTo("true ONLINE");
  }

  /** Whether the order's invoice has the moment that the order was placed, and the way it is paid. */
  private String invoiceOf(Placed order) {
    return database.queryForObject(
        """
        SELECT (i.ordered_at = o.placed_at) || ' ' || i.payment_method
          FROM invoice.invoices i JOIN orders.orders o ON o.id = i.order_id
         WHERE i.order_id = ?
        """,
        String.class,
        order.id().value());
  }

  /** S2: an order in cash, with a delivery fee and a fee for cash: the fees stand on the invoice, each as a line. */
  @Test
  void anOrderInCashWithFeesIsShipped() {
    Map<String, Object> cash = database.queryForMap("SELECT fee_paise FROM orders.cash_rule");
    Map<String, Object> delivery = database.queryForMap("SELECT fee_paise, free_from_paise FROM orders.delivery_fee_rule");
    try {
      database.update("UPDATE orders.cash_rule SET fee_paise = 2900");
      database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 4900, free_from_paise = NULL");
      Placed order = shipping.packedInCash(shopper);
      long total =
          database.queryForObject("SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());

      JsonNode shipped = assertShipped(shipping.ship(order, courier, "AWB3003", UUID.randomUUID()), order);

      assertThat(
              database.queryForList(
                  """
                  SELECT l.kind || ' ' || l.gst_rate_bps || ' ' || l.amount_paise
                    FROM invoice.invoice_lines l JOIN invoice.invoices i ON i.id = l.invoice_id
                   WHERE i.order_id = ? ORDER BY l.position
                  """,
                  String.class,
                  order.id().value()))
          .containsExactly("GOODS 1800 2999900", "DELIVERY_FEE 1800 4900", "CASH_FEE 1800 2900");
      assertThat(
              database.queryForObject(
                  "SELECT total_paise FROM invoice.invoices WHERE number = ?",
                  Long.class,
                  shipped.required("invoiceNumber").asString()))
          .isEqualTo(total)
          .isEqualTo(2999900 + 4900 + 2900);
      assertThat(shipping.emailOf(order).text()).contains("Please keep ₹30,077 ready for the courier, in cash.");
      assertThat(invoiceOf(order)).isEqualTo("true CASH_ON_DELIVERY");
    } finally {
      database.update("UPDATE orders.cash_rule SET fee_paise = ?", cash.get("fee_paise"));
      database.update(
          "UPDATE orders.delivery_fee_rule SET fee_paise = ?, free_from_paise = ?",
          delivery.get("fee_paise"),
          delivery.get("free_from_paise"));
    }
  }

  /** S3: an admin ships only from PACKED, and the table says so before anything of the order is read. */
  @Test
  void anAdminShipsOnlyFromPacked() {
    Placed confirmed = cancelling.inCash(shopper);
    Placed packed = shipping.packedInCash();
    Facts before = shipping.factsOf(packed);

    for (String from :
        List.of("PENDING_PAYMENT", "CONFIRMED", "SHIPPED", "DELIVERED", "RTO", "RETURN_REQUESTED", "RETURNED", "CANCELLED")) {
      for (Placed order : List.of(confirmed, packed)) {
        assertThat(
                statements.causedBy(
                    () ->
                        assertRefused(
                            Shipping.ship(admin, order.number(), from, courier, "AWB4004", UUID.randomUUID().toString()),
                            409,
                            "illegal_transition"),
                    "orders",
                    "invoice",
                    "shipping"))
            .as("from %s, nothing is read", from)
            .isZero();
      }
    }
    assertRefused(shipping.ship(confirmed, courier, "AWB4004", UUID.randomUUID()), 409, "order_status_changed");
    assertRefused(
        Shipping.ship(admin, "PK0001-99999", "PACKED", courier, "AWB4004", UUID.randomUUID().toString()),
        404,
        "order_not_found");
    assertThat(shipping.factsOf(packed)).isEqualTo(before);
    assertThat(shipping.factsOf(confirmed).requests()).isEmpty();
  }

  /** S4: an order that an admin cancelled since their page showed it packed is not shipped, and has no invoice. */
  @Test
  void anOrderCancelledMeanwhileIsNotShipped() {
    Placed order = shipping.packedInCash(shopper);
    Answer cancelled =
        Cancelling.cancelAsAdmin(admin, order.number(), "PACKED", "OUT_OF_STOCK", "Box crushed.", UUID.randomUUID().toString());
    assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);

    assertRefused(shipping.ship(order, courier, "AWB5005", UUID.randomUUID()), 409, "order_status_changed");

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("CANCELLED");
    assertThat(facts.invoices()).isEmpty();
    assertThat(facts.shipments()).isEmpty();
    assertThat(facts.requests()).isEmpty();
    assertThat(facts.stock()).isEqualTo("RELEASED");
  }

  /** S5: what the form lacks, or holds wrongly, is a field error, and changes nothing. */
  @Test
  void aFormWithoutACourierOrANumberChangesNothing() {
    Placed order = shipping.packedInCash(shopper);
    Facts before = shipping.factsOf(order);
    String path = "/api/v1/admin/orders/" + order.number() + "/shipment";
    Browser browser = admin.browser();
    Map<String, String> whole = Map.of("from", "PACKED", "courierId", courier, "trackingNumber", "AWB6006");

    List<Answer> answers =
        List.of(
            Shipping.ship(admin, order.number(), "PACKED", null, "AWB6006", UUID.randomUUID().toString()),
            Shipping.ship(admin, order.number(), "PACKED", courier, null, UUID.randomUUID().toString()),
            Shipping.ship(admin, order.number(), "PACKED", courier, " \n\t ", UUID.randomUUID().toString()),
            Shipping.ship(admin, order.number(), "PACKED", courier, "A".repeat(41), UUID.randomUUID().toString()),
            Shipping.ship(admin, order.number(), "PACKED", "not-a-courier", "AWB6006", UUID.randomUUID().toString()),
            Shipping.ship(admin, order.number(), null, courier, "AWB6006", UUID.randomUUID().toString()),
            browser.post(path, whole),
            browser.postOnce(path, "not-a-key", whole));

    assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(400));
    assertThat(answers.get(0).body()).contains("courierId");
    assertThat(answers.get(1).body()).contains("trackingNumber");
    assertThat(shipping.factsOf(order)).isEqualTo(before);
    assertShipped(shipping.ship(order, courier, "A".repeat(40), UUID.randomUUID()), order);
  }

  /** S6: a courier that does not exist, and one that the shop no longer offers, carry no new parcel. */
  @Test
  void anUnknownOrAHiddenCourierCarriesNoNewParcel() {
    Placed order = shipping.packedInCash(shopper);
    Facts before = shipping.factsOf(order);
    String hidden = shipping.courier();
    shipping.hide(hidden);

    assertRefused(shipping.ship(order, UUID.randomUUID().toString(), "AWB7007", UUID.randomUUID()), 404, "courier_not_found");
    assertRefused(shipping.ship(order, hidden, "AWB7007", UUID.randomUUID()), 409, "courier_hidden");

    assertThat(shipping.factsOf(order)).isEqualTo(before);
  }

  /**
   * S7: while the tax settings could issue no invoice, nothing begins, and the order can still be cancelled: without
   * the details, and once the shop is registered in another state than the order was taxed from.
   */
  @Test
  void settingsThatIssueNoInvoiceStopTheShippingBeforeItBegins() {
    Placed incomplete = shipping.packedInCash(shopper);
    Placed moved = shipping.packedInCash();
    Facts before = shipping.factsOf(incomplete);

    TaxSettingsPage.asANewShopHasThem(database);
    assertRefused(shipping.ship(incomplete, courier, "AWB8008", UUID.randomUUID()), 409, "invoice_settings_incomplete");
    TaxSettingsPage.complete(admin.browser());
    TaxSettingsPage.moveToKarnataka(admin.browser());
    assertRefused(shipping.ship(moved, courier, "AWB8009", UUID.randomUUID()), 409, "invoice_state_changed");

    assertThat(shipping.factsOf(incomplete)).isEqualTo(before);
    assertThat(shipping.factsOf(moved).requests()).isEmpty();
    Answer cancelled =
        Cancelling.cancelAsAdmin(admin, incomplete.number(), "PACKED", "OTHER", "Settings.", UUID.randomUUID().toString());
    assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);
  }

  /** S8: the key of a shipping, with another courier or number, is a mistake of the page, and changes nothing. */
  @Test
  void theKeyOfAShippingCannotShipAnotherParcel() {
    Placed order = shipping.packedInCash(shopper);
    UUID key = UUID.randomUUID();
    assertShipped(shipping.ship(order, courier, "AWB9009", key), order);
    Facts shipped = shipping.factsOf(order);

    assertRefused(shipping.ship(order, courier, "AWB9010", key), 400, "move_key_reused");
    assertRefused(shipping.ship(order, shipping.courier(), "AWB9009", key), 400, "move_key_reused");

    assertThat(shipping.factsOf(order)).isEqualTo(shipped);
  }

  /**
   * S9 and S10: once shipping began, only its parcel finishes it: another parcel is refused while the order is packed,
   * and once it is shipped, and so is an admin's cancel. The same parcel with a new key finishes it, as the admin who
   * began it.
   */
  @Test
  void onceShippingBeganOnlyItsParcelFinishesIt() {
    Placed order = shipping.packedInCash(shopper);
    var began = new com.polluxkart.shared.UserId(UUID.randomUUID());
    ShipRequestRows.write(database, order.id(), began, UUID.fromString(courier), "AWB1111");

    assertRefused(shipping.ship(order, courier, "AWB2222", UUID.randomUUID()), 409, "order_being_shipped");
    assertRefused(
        Cancelling.cancelAsAdmin(admin, order.number(), "PACKED", "OTHER", "Too late.", UUID.randomUUID().toString()),
        409,
        "order_being_shipped");
    assertThat(shipping.factsOf(order).status()).isEqualTo("PACKED");

    assertShipped(shipping.ship(order, courier, " AWB1111 ", UUID.randomUUID()), order);

    Facts facts = shipping.factsOf(order);
    assertThat(facts.status()).isEqualTo("SHIPPED");
    assertThat(facts.invoices()).hasSize(1);
    assertThat(facts.shipments()).containsExactly(courier + " AWB1111");
    assertThat(
            database.queryForObject(
                "SELECT actor_id FROM orders.order_status_history WHERE order_id = ? AND to_status = 'SHIPPED'",
                UUID.class,
                order.id().value()))
        .as("the admin who began")
        .isEqualTo(began.value());
    assertRefused(shipping.ship(order, courier, "AWB3333", UUID.randomUUID()), 409, "order_status_changed");
  }

  /** S11: a courier without a tracking page: the parcel and its email have no link, and name the courier. */
  @Test
  void aCourierWithoutATrackingPageGivesNoLink() {
    String town = shipping.courier(null);
    Placed order = shipping.packedInCash(shopper);

    JsonNode shipped = assertShipped(shipping.ship(order, town, "TP-42", UUID.randomUUID()), order);

    assertThat(shipped.required("shipment").path("trackingLink").isNull()).isTrue();
    OutgoingEmail email = shipping.emailOf(order);
    assertThat(email.text())
        .contains(
            "Its tracking number is TP-42. Ask " + shipping.nameOf(town) + " with this number where your parcel is.",
            "Please keep ₹29,999 ready for the courier, in cash.")
        .doesNotContain("Follow your parcel");
    assertThat(email.html()).doesNotContain("Follow your parcel");
  }

  /** S12: a tracking page corrected after the parcel left mends the link that the order's answers show. */
  @Test
  void aCorrectedTrackingPageMendsTheLinkOfAnOldParcel() {
    Placed order = shipping.packedInCash(shopper);
    assertShipped(shipping.ship(order, courier, "AWB1212", UUID.randomUUID()), order);

    shipping.changePage(courier, "https://track.example/parcel?awb={number}");

    assertThat(shipping.adminRead(order).required("shipment").required("trackingLink").asString())
        .isEqualTo("https://track.example/parcel?awb=AWB1212");
    assertThat(Cancelling.read(shopper, order).required("shipment").required("trackingLink").asString())
        .isEqualTo("https://track.example/parcel?awb=AWB1212");
  }

  /** S13: the admin's answer says which moves are possible now, how shipping began, and the parcel. */
  @Test
  void theAdminsAnswerFollowsTheShipping() {
    Placed order = cancelling.inCash(shopper);
    JsonNode confirmed = shipping.adminRead(order);
    assertThat(moves(confirmed)).containsExactly("PACKED", "CANCELLED");
    assertThat(confirmed.required("shipRequest").isNull()).isTrue();
    assertThat(confirmed.required("shipment").isNull()).isTrue();

    assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    JsonNode packed = shipping.adminRead(order);
    assertThat(moves(packed)).containsExactly("SHIPPED", "CANCELLED");
    assertThat(packed.required("refundIfCancelledPaise").asLong()).isZero();

    ShipRequestRows.write(database, order.id(), new com.polluxkart.shared.UserId(admin.id()), UUID.fromString(courier), "AWB1313");
    JsonNode began = shipping.adminRead(order);
    assertThat(moves(began)).containsExactly("SHIPPED");
    assertThat(began.required("refundIfCancelledPaise").isNull()).isTrue();
    JsonNode request = began.required("shipRequest");
    assertThat(request.required("courierId").asString()).isEqualTo(courier);
    assertThat(request.required("trackingNumber").asString()).isEqualTo("AWB1313");
    assertThat(request.required("askedBy").asString()).isEqualTo(admin.id().toString());
    assertThat(request.required("askedAt").isString()).isTrue();
    assertThat(request.required("ewayBillNumber").isNull()).as("a parcel below the limit, of #431").isTrue();
    assertThat(request.size()).isEqualTo(5);
    assertThat(began.required("shipment").isNull()).isTrue();

    assertShipped(shipping.ship(order, courier, "AWB1313", UUID.randomUUID()), order);
    JsonNode shipped = shipping.adminRead(order);
    assertThat(moves(shipped)).containsExactly("DELIVERED", "RTO");
    JsonNode parcel = shipped.required("shipment");
    assertThat(parcel.required("courier").asString()).isEqualTo(shipping.nameOf(courier));
    assertThat(parcel.required("trackingNumber").asString()).isEqualTo("AWB1313");
    assertThat(parcel.required("trackingLink").asString()).isEqualTo("https://courier.example/track/AWB1313");
    assertThat(parcel.required("shippedAt").isString()).isTrue();
    assertThat(parcel.size()).isEqualTo(4);
  }

  /** S14: the shopper's own order has its parcel once it left, and none before. */
  @Test
  void theShopperSeesTheParcelOnceItLeft() {
    Placed order = shipping.packedInCash(shopper);
    assertThat(Cancelling.read(shopper, order).required("shipment").isNull()).isTrue();

    assertShipped(shipping.ship(order, courier, "AWB1414", UUID.randomUUID()), order);

    JsonNode parcel = Cancelling.read(shopper, order).required("shipment");
    assertThat(parcel.required("courier").asString()).isEqualTo(shipping.nameOf(courier));
    assertThat(parcel.required("trackingNumber").asString()).isEqualTo("AWB1414");
    assertThat(parcel.required("trackingLink").asString()).isEqualTo("https://courier.example/track/AWB1414");
    assertThat(parcel.size()).isEqualTo(4);
  }

  /** S15: only an admin who entered the code packs and ships. */
  @Test
  void onlyAnAdminWithTheCodePacksAndShips() {
    Placed confirmed = cancelling.inCash(shopper);
    Placed packed = shipping.packedInCash();
    Facts confirmedBefore = shipping.factsOf(confirmed);
    Facts packedBefore = shipping.factsOf(packed);
    String key = UUID.randomUUID().toString();

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Shipping.pack(who, confirmed.number(), "CONFIRMED", key).status()).isEqualTo(403);
      assertThat(Shipping.ship(who, packed.number(), "PACKED", courier, "AWB1515", key).status()).isEqualTo(403);
    }
    Browser signedOut = new Browser(port);
    assertThat(
            signedOut
                .postOnce("/api/v1/admin/orders/" + confirmed.number() + "/packing", key, Map.of("from", "CONFIRMED"))
                .status())
        .isEqualTo(401);
    assertThat(
            signedOut
                .postOnce(
                    "/api/v1/admin/orders/" + packed.number() + "/shipment",
                    key,
                    Map.of("from", "PACKED", "courierId", courier, "trackingNumber", "AWB1515"))
                .status())
        .isEqualTo(401);
    assertThat(shipping.factsOf(confirmed)).isEqualTo(confirmedBefore);
    assertThat(shipping.factsOf(packed)).isEqualTo(packedBefore);
  }

  private static List<String> moves(JsonNode order) {
    return order.required("allowedMoves").valueStream().map(JsonNode::asString).toList();
  }
}
