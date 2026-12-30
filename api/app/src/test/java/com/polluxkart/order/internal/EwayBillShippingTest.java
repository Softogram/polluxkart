package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Paying.assertRefused;
import static com.polluxkart.order.internal.Shipping.assertPacked;
import static com.polluxkart.order.internal.Shipping.assertShipped;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Shipping.Facts;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * An admin ships a sale worth Rs 50,000 or more only with the number of its e-way bill (#431), over the address of the
 * admin's page of the order, with orders placed through the checkout and paid online: an order in cash costs at most
 * Rs 50,000. The ids are those of docs/design/test/issue-431-e-way-bills.md.
 */
@IntegrationTest
class EwayBillShippingTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Shipping shipping;
  private Cancelling cancelling;
  private Shopper shopper;
  private String courier;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    shipping = new Shipping(shop, people, port);
    cancelling = shipping.cancelling;
    shopper = cancelling.shopper();
    courier = shipping.courier();
  }

  @AfterEach
  void asANewShopHasIt() {
    shipping.tidyUp();
    RazorpayStandIn.answerAgain();
  }

  /**
   * S1: an order of three phones, worth Rs 91,997, is refused without an e-way bill and nothing is written; with its
   * number typed in groups of four, it ships as #149 ships an order, and the request holds the twelve digits.
   */
  @Test
  void aParcelAboveTheLimitLeavesOnlyWithItsEwayBill() {
    Placed order = packedWithThreePhones();
    Facts before = shipping.factsOf(order);
    String tracking = "AWB-S1-" + order.number();

    assertRefused(shipping.ship(order, courier, tracking, UUID.randomUUID()), 400, "eway_bill_needed");
    assertThat(shipping.factsOf(order)).isEqualTo(before);
    assertThat(numbersOf(order)).isEmpty();

    String ewayBill = TypedEwayBills.next();
    assertShipped(shipping.ship(order, courier, tracking, spaced(ewayBill), UUID.randomUUID()), order);

    Facts after = shipping.factsOf(order);
    assertThat(after.status()).isEqualTo("SHIPPED");
    assertThat(after.stock()).isEqualTo("CONSUMED");
    assertThat(after.invoices()).hasSize(1);
    assertThat(after.shipments()).containsExactly(courier + " " + tracking);
    assertThat(after.emails()).isOne();
    assertThat(requestedEwayBillOf(order)).isEqualTo(ewayBill);
    assertThat(numbersOf(order)).containsExactly(ewayBill);
  }

  /** S2: an order of exactly Rs 50,000 needs one, and one of Rs 49,999.99 ships without one. */
  @Test
  void theLimitItselfNeedsOneAndOnePaisaLessDoesNot() {
    Placed atTheLimit = packed(cancelling.phoneAt(5_000_000), 1);
    assertThat(consignmentOf(atTheLimit)).isEqualTo("5000000 true");
    assertRefused(
        shipping.ship(atTheLimit, courier, "AWB-S2-" + atTheLimit.number(), UUID.randomUUID()),
        400,
        "eway_bill_needed");
    String ewayBill = TypedEwayBills.next();
    assertShipped(
        shipping.ship(atTheLimit, courier, "AWB-S2-" + atTheLimit.number(), ewayBill, UUID.randomUUID()), atTheLimit);
    assertThat(requestedEwayBillOf(atTheLimit)).isEqualTo(ewayBill);

    Placed below = packed(cancelling.phoneAt(4_999_999), 1);
    assertThat(consignmentOf(below)).isEqualTo("4999999 false");
    assertShipped(shipping.ship(below, courier, "AWB-S2-" + below.number(), UUID.randomUUID()), below);
    assertThat(requestedEwayBillOf(below)).isNull();
  }

  /** S3: a number that another order's parcel names is refused, typed as it was or with spaces, and nothing is written. */
  @Test
  void oneNumberNamesOneParcel() {
    Placed first = packedWithThreePhones();
    String ewayBill = TypedEwayBills.next();
    assertShipped(shipping.ship(first, courier, "AWB-S3-" + first.number(), ewayBill, UUID.randomUUID()), first);

    Placed second = packedWithThreePhones();
    Facts before = shipping.factsOf(second);
    for (String typed : List.of(ewayBill, spaced(ewayBill))) {
      assertRefused(
          shipping.ship(second, courier, "AWB-S3-" + second.number(), typed, UUID.randomUUID()),
          409,
          "eway_bill_number_used");
    }
    assertThat(shipping.factsOf(second)).isEqualTo(before);
    assertThat(numbersOf(second)).isEmpty();
    assertThat(numbersOf(first)).containsExactly(ewayBill);
  }

  /**
   * S4: eleven digits, thirteen and a letter are refused, and an empty field is no number; below the limit, a number is
   * checked and kept too.
   */
  @Test
  void aNumberIsTwelveDigits() {
    Placed order = packedWithThreePhones();
    Facts before = shipping.factsOf(order);
    String tracking = "AWB-S4-" + order.number();

    for (String typed : List.of("43100000001", "4310000000012", "43100000000A", "4310 0000 000")) {
      assertRefused(shipping.ship(order, courier, tracking, typed, UUID.randomUUID()), 400, "eway_bill_number_invalid");
    }
    for (String typed : List.of("", "   ")) {
      assertRefused(shipping.ship(order, courier, tracking, typed, UUID.randomUUID()), 400, "eway_bill_needed");
    }
    assertThat(shipping.factsOf(order)).isEqualTo(before);

    Placed small = shipping.packedAndPaid(shopper).order();
    assertRefused(
        shipping.ship(small, courier, "AWB-S4-" + small.number(), "4310", UUID.randomUUID()),
        400,
        "eway_bill_number_invalid");
    String ewayBill = TypedEwayBills.next();
    assertShipped(shipping.ship(small, courier, "AWB-S4-" + small.number(), ewayBill, UUID.randomUUID()), small);
    assertThat(requestedEwayBillOf(small)).as("taken below the limit too").isEqualTo(ewayBill);
  }

  /**
   * S5: a shipping that stopped after its request is finished by the same parcel, with its e-way bill, whatever the
   * key; another number, or none, is another parcel, and once the order left it is too late for one.
   */
  @Test
  void theSameNumberFinishesAStoppedShipping() {
    Placed order = packedWithThreePhones();
    String tracking = "AWB-S5-" + order.number();
    String ewayBill = TypedEwayBills.next();
    UUID began =
        ShipRequestRows.write(
            database, order.id(), new UserId(shipping.admin.id()), UUID.fromString(courier), tracking, ewayBill);
    Facts stopped = shipping.factsOf(order);

    assertRefused(
        shipping.ship(order, courier, tracking, TypedEwayBills.next(), UUID.randomUUID()), 409, "order_being_shipped");
    assertRefused(shipping.ship(order, courier, tracking, UUID.randomUUID()), 409, "order_being_shipped");
    assertRefused(shipping.ship(order, courier, tracking, TypedEwayBills.next(), began), 400, "move_key_reused");
    assertThat(shipping.factsOf(order)).isEqualTo(stopped);

    assertShipped(shipping.ship(order, courier, tracking, spaced(ewayBill), UUID.randomUUID()), order);
    assertShipped(shipping.ship(order, courier, tracking, ewayBill, began), order);
    assertRefused(
        shipping.ship(order, courier, tracking, TypedEwayBills.next(), UUID.randomUUID()), 409, "order_status_changed");

    Facts after = shipping.factsOf(order);
    assertThat(after.invoices()).hasSize(1);
    assertThat(after.shipments()).hasSize(1);
    assertThat(after.emails()).isOne();
    assertThat(requestedEwayBillOf(order)).isEqualTo(ewayBill);
  }

  /**
   * S6: the admin's answer says what a packed order is worth and whether it needs an e-way bill, says nothing of it
   * before or after, and names the number once it shipped.
   */
  @Test
  void theAdminsPageSaysWhatTheParcelIsWorth() {
    Cancelling.Paid paid = cancelling.paidWithTwoLines(shopper);
    Placed order = paid.order();
    assertThat(shipping.adminRead(order).required("consignment").isNull()).as("confirmed").isTrue();

    assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    JsonNode packed = shipping.adminRead(order);
    JsonNode consignment = packed.required("consignment");
    assertThat(consignment.required("valuePaise").asLong()).isEqualTo(packed.required("totalPaise").asLong());
    assertThat(consignment.required("valuePaise").asLong()).isEqualTo(2 * 2_999_900L + 3_199_900L);
    assertThat(consignment.required("ewayBillNeeded").asBoolean()).isTrue();
    assertThat(consignment.size()).isEqualTo(2);

    String ewayBill = TypedEwayBills.next();
    assertShipped(shipping.ship(order, courier, "AWB-S6-" + order.number(), ewayBill, UUID.randomUUID()), order);
    JsonNode shipped = shipping.adminRead(order);
    assertThat(shipped.required("consignment").isNull()).as("shipped").isTrue();
    assertThat(shipped.required("shipRequest").required("ewayBillNumber").asString()).isEqualTo(ewayBill);

    Placed small = shipping.packedAndPaid(shopper).order();
    assertThat(consignmentOf(small)).isEqualTo("2999900 false");
  }

  /** S7: four admins at once ship four orders with one number: one ships, and three are told that it is used. */
  @Test
  void fourOrdersAtOnceWithOneNumberShipOnce() throws Exception {
    List<Placed> orders = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      orders.add(packedWithThreePhones());
    }
    String ewayBill = TypedEwayBills.next();
    List<Callable<Answer>> calls = new ArrayList<>();
    for (Placed order : orders) {
      calls.add(() -> shipping.ship(order, courier, "AWB-S7-" + order.number(), ewayBill, UUID.randomUUID()));
    }

    List<Answer> answers = atOnce(calls);

    assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(1);
    assertThat(answers.stream().filter(answer -> answer.status() != 200))
        .hasSize(3)
        .allSatisfy(answer -> assertRefused(answer, 409, "eway_bill_number_used"));
    int shipped = answers.indexOf(answers.stream().filter(answer -> answer.status() == 200).findFirst().orElseThrow());
    for (int i = 0; i < orders.size(); i++) {
      Facts facts = shipping.factsOf(orders.get(i));
      assertThat(facts.status()).isEqualTo(i == shipped ? "SHIPPED" : "PACKED");
      assertThat(facts.requests()).hasSize(i == shipped ? 1 : 0);
      assertThat(facts.invoices()).hasSize(i == shipped ? 1 : 0);
    }
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM orders.eway_bill_numbers WHERE number = ?", Integer.class, ewayBill))
        .isOne();
  }

  /** An order of two black phones and a blue one, Rs 91,997, paid online and packed. */
  private Placed packedWithThreePhones() {
    Placed order = cancelling.paidWithTwoLines(shopper).order();
    assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    return order;
  }

  /** An order of this many units of the version, paid online and packed. */
  private Placed packed(String version, int units) {
    Placed order = cancelling.paid(shopper, version, units).order();
    assertPacked(shipping.pack(order, "CONFIRMED", UUID.randomUUID()), order);
    return order;
  }

  /** The admin's answer's consignment, as "value needed". */
  private String consignmentOf(Placed order) {
    JsonNode consignment = shipping.adminRead(order).required("consignment");
    return consignment.required("valuePaise").asLong() + " " + consignment.required("ewayBillNeeded").asBoolean();
  }

  private @Nullable String requestedEwayBillOf(Placed order) {
    return database.queryForObject(
        "SELECT eway_bill_number FROM orders.ship_requests WHERE order_id = ?", String.class, order.id().value());
  }

  /** The e-way bill numbers that the shop keeps for the order, of both its parcels. */
  private List<String> numbersOf(Placed order) {
    return database.queryForList(
        "SELECT number FROM orders.eway_bill_numbers WHERE order_id = ? ORDER BY number",
        String.class,
        order.id().value());
  }

  /** As the portal prints it, in groups of four. */
  static String spaced(String ewayBill) {
    return ewayBill.substring(0, 4) + " " + ewayBill.substring(4, 8) + " " + ewayBill.substring(8);
  }

  private static <T> List<T> atOnce(List<? extends Callable<? extends T>> calls) throws Exception {
    ExecutorService threads = Executors.newFixedThreadPool(calls.size());
    try {
      CyclicBarrier gate = new CyclicBarrier(calls.size());
      List<Future<? extends T>> running = new ArrayList<>();
      for (Callable<? extends T> call : calls) {
        running.add(
            threads.submit(
                () -> {
                  gate.await();
                  return call.call();
                }));
      }
      List<T> answers = new ArrayList<>();
      for (Future<? extends T> answer : running) {
        answers.add(answer.get(60, TimeUnit.SECONDS));
      }
      return answers;
    } finally {
      threads.shutdownNow();
      assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }
  }
}
