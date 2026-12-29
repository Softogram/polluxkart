package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Delivering.assertCollected;
import static com.polluxkart.order.internal.Delivering.assertDelivered;
import static com.polluxkart.order.internal.Paying.assertRefused;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Delivering.Facts;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.CollectedCash;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

/**
 * An admin records that the courier paid the shop the cash of an order paid in cash on delivery (#150), over the
 * address of the admin's page of the order: once for each order, and only for an order in cash that reached its
 * shopper. The ids are those of docs/design/test/issue-150-mark-delivered-and-cash-collected.md.
 */
@IntegrationTest
class CashCollectedTest {

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;

  private Delivering delivering;
  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;

  @BeforeEach
  void aShopperAnAdminACourierAndCompleteTaxSettings() {
    delivering = new Delivering(shop, people, port);
    cancelling = delivering.cancelling;
    shopper = cancelling.shopper();
    admin = delivering.admin;
  }

  @AfterEach
  void asANewShopHasIt() {
    delivering.tidyUp();
  }

  /**
   * C1: the cash of a delivered order is recorded: one record with the key, the admin and the moment, the payment
   * status collected, and one audit entry of that change. The order stays delivered, and the admin's answer names who
   * recorded it.
   */
  @Test
  void anAdminRecordsTheCashOfADeliveredOrder() {
    Placed order = delivering.deliveredInCash(shopper);
    Facts delivered = delivering.factsOf(order);
    UUID key = UUID.randomUUID();

    JsonNode collected = assertCollected(delivering.recordCash(order, key), order);

    Instant at = Instant.parse(collected.required("collectedAt").asString());
    assertThat(delivering.factsOf(order))
        .isEqualTo(
            new Facts(
                "DELIVERED",
                "COD_COLLECTED",
                delivered.moves(),
                delivered.parcels(),
                1,
                List.of(key + " " + admin.id() + " " + micros(at)),
                1));
    Map<String, Object> entry = delivering.cashEntryOf(order);
    assertThat(entry).containsEntry("actor", "ADMIN").containsEntry("actor_id", admin.id());
    assertThat(((Timestamp) entry.get("happened_at")).toInstant()).isEqualTo(at);
    assertThat((String) entry.get("changes"))
        .contains("ORDER_PAYMENT_STATUS")
        .contains("COD_PENDING")
        .contains("COD_COLLECTED");
    JsonNode read = delivering.adminRead(order);
    assertThat(read.required("paymentStatus").asString()).isEqualTo("COD_COLLECTED");
    assertThat(read.required("mayRecordCash").asBoolean()).as("recorded once").isFalse();
    JsonNode who = read.required("cashCollection");
    assertThat(who.required("collectedBy").asString()).isEqualTo(admin.id().toString());
    assertThat(Instant.parse(who.required("collectedAt").asString())).isEqualTo(at);
    assertThat(who.size()).isEqualTo(2);
    assertThat(Cancelling.read(shopper, order).required("paymentStatus").asString()).isEqualTo("COD_COLLECTED");
  }

  /** C2: the same press again gets the first answer, and records nothing more. */
  @Test
  void theSamePressAgainGetsTheFirstAnswer() {
    Placed order = delivering.deliveredInCash(shopper);
    UUID key = UUID.randomUUID();
    JsonNode first = assertCollected(delivering.recordCash(order, key), order);
    Facts once = delivering.factsOf(order);

    JsonNode again = assertCollected(delivering.recordCash(order, key), order);

    assertThat(again).isEqualTo(first);
    assertThat(delivering.factsOf(order)).isEqualTo(once);
    assertThat(once.collections()).hasSize(1);
    assertThat(once.cashEntries()).isOne();
  }

  /** C3: another press, after the cash was recorded, is told so, and records nothing. */
  @Test
  void anotherPressAfterwardsIsToldTheCashIsRecorded() {
    Placed order = delivering.deliveredInCash(shopper);
    assertCollected(delivering.recordCash(order, UUID.randomUUID()), order);
    Facts once = delivering.factsOf(order);

    assertRefused(delivering.recordCash(order, UUID.randomUUID()), 409, "cash_collected_already");

    assertThat(delivering.factsOf(order)).isEqualTo(once);
  }

  /** C4: an order paid online has no cash to record. */
  @Test
  void anOrderPaidOnlineHasNoCash() {
    Placed order = delivering.shippedAndPaid(shopper).order();
    assertDelivered(delivering.deliver(order, UUID.randomUUID()), order);
    Facts delivered = delivering.factsOf(order);

    assertRefused(delivering.recordCash(order, UUID.randomUUID()), 409, "not_paid_in_cash");

    assertThat(delivering.factsOf(order)).isEqualTo(delivered);
    assertThat(delivered.payment()).isEqualTo("CAPTURED");
  }

  /**
   * C5: the cash of an order that did not reach its shopper is not recorded: not yet, or not any more. Each has its
   * own shopper, because the shop allows a shopper only so many open orders in cash.
   */
  @Test
  void theCashOfAnOrderThatIsNotDeliveredIsNotRecorded() {
    Placed confirmed = cancelling.inCash(cancelling.shopper());
    Placed packed = delivering.shipping.packedInCash(cancelling.shopper());
    Placed shipped = delivering.shippedInCash(cancelling.shopper());
    Placed sentBack = delivering.shippedInCash(cancelling.shopper());
    // Since #152 a parcel comes back through the admin's address, with what came back of each line.
    SendingBack.assertSentBack(
        SendingBack.sendBack(
            delivering.admin, sentBack.number(), "SHIPPED", List.of(1), null, UUID.randomUUID().toString()),
        sentBack);
    Shopper changedTheirMind = cancelling.shopper();
    Placed cancelled = cancelling.inCash(changedTheirMind);
    assertThat(Cancelling.cancel(changedTheirMind, cancelled, "CONFIRMED", UUID.randomUUID()).status()).isEqualTo(200);

    for (Placed order : List.of(confirmed, packed, shipped, sentBack, cancelled)) {
      Facts before = delivering.factsOf(order);

      assertRefused(delivering.recordCash(order, UUID.randomUUID()), 409, "order_not_delivered");

      assertThat(delivering.factsOf(order)).as(before.status()).isEqualTo(before);
      assertThat(delivering.adminRead(order).required("mayRecordCash").asBoolean()).as(before.status()).isFalse();
    }
  }

  /**
   * C6: a delivered order whose return was asked for had its cash taken at the door. Since #401 a return of an order in
   * cash is accepted only once its cash is recorded, and then its cash is owed, so the cash of a returned order is
   * never recorded after it (ReturnAcceptTest A2 and A3).
   */
  @Test
  void theCashOfAReturnIsRecorded() {
    // Since #151 an admin records a return asked for, with its reason.
    AdminReturns returns = shop.getBean(AdminReturns.class);
    Placed asked = delivering.deliveredInCash(shopper);
    returns.ask(admin(), asked.number(), OrderStatus.DELIVERED, ReturnReason.FAULTY, null, key());
    assertThat(delivering.adminRead(asked).required("mayRecordCash").asBoolean()).isTrue();

    assertCollected(delivering.recordCash(asked, UUID.randomUUID()), asked);

    Facts facts = delivering.factsOf(asked);
    assertThat(facts.payment()).isEqualTo("COD_COLLECTED");
    assertThat(facts.collections()).hasSize(1);
    returns.accept(admin(), asked.number(), OrderStatus.RETURN_REQUESTED, List.of(1), null, key());
    assertThat(delivering.adminRead(asked).required("mayRecordCash").asBoolean()).as("its cash is owed").isFalse();
    assertThat(delivering.factsOf(asked).payment()).isEqualTo("REFUND_PENDING");
    assertThat(delivering.factsOf(asked).collections()).hasSize(1);
  }

  /** C7: the key that recorded the cash of one order records nothing of another. */
  @Test
  void theKeyOfOneOrdersCashRecordsNoOther() {
    Placed first = delivering.deliveredInCash(shopper);
    Placed second = delivering.deliveredInCash(shopper);
    UUID key = UUID.randomUUID();
    assertCollected(delivering.recordCash(first, key), first);
    Facts before = delivering.factsOf(second);

    assertRefused(delivering.recordCash(second, key), 400, "cash_key_reused");

    assertThat(delivering.factsOf(second)).isEqualTo(before);
    assertCollected(delivering.recordCash(second, UUID.randomUUID()), second);
  }

  /** C8: no such number; only an admin who entered the code; no key. */
  @Test
  void onlyAnAdminWithTheCodeRecordsTheCashOfAnOrder() {
    assertRefused(
        Delivering.recordCash(admin, "PK0001-99999", UUID.randomUUID().toString()), 404, "order_not_found");
    Placed order = delivering.deliveredInCash(shopper);
    Facts before = delivering.factsOf(order);
    String key = UUID.randomUUID().toString();
    String path = "/api/v1/admin/orders/" + order.number() + "/cash-collection";

    for (Person who : List.of(shopper.person(), people.adminWithoutCode(port))) {
      assertThat(Delivering.recordCash(who, order.number(), key).status()).isEqualTo(403);
    }
    assertThat(new Browser(port).postOnce(path, key, Map.of()).status()).isEqualTo(401);
    assertThat(admin.browser().post(path, Map.of()).status()).as("no key").isEqualTo(400);
    assertThat(admin.browser().postOnce(path, "not-a-key", Map.of()).status()).isEqualTo(400);
    assertThat(delivering.factsOf(order)).isEqualTo(before);
  }

  /**
   * C9: the moment of a record is cut to the microsecond that the database keeps, so a repeat answers the same. This
   * Mac's clock gives no finer moments, so the service is built here with a clock that does.
   */
  @Test
  void theMomentOfTheCashIsKeptToTheMicrosecond() {
    Placed order = delivering.deliveredInCash(shopper);
    var finer =
        new CashCollections(
            shop.getBean(OrderBook.class),
            shop.getBean(CollectedCash.class),
            shop,
            Clock.fixed(Instant.parse("2026-12-28T10:00:00.123456789Z"), ZoneOffset.UTC),
            shop.getBean(PlatformTransactionManager.class));
    UUID key = UUID.randomUUID();

    CashCollection first = finer.record(admin(), order.number(), key);

    assertThat(first.at()).isEqualTo(Instant.parse("2026-12-28T10:00:00.123456Z"));
    assertThat(finer.record(admin(), order.number(), key)).isEqualTo(first);
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private UserId admin() {
    return new UserId(admin.id());
  }

  private static UUID key() {
    return UUID.randomUUID();
  }

  private static String micros(Instant at) {
    return Long.toString(at.getEpochSecond() * 1_000_000 + at.getNano() / 1_000);
  }
}
