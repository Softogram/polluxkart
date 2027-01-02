package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.identity.api.AccountDeletionApi;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.invoice.TaxSettingsPage;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.Checkout;
import com.polluxkart.order.api.LeavingShoppersApi;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.api.OrderReplacementShipped;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.api.OrderShipped;
import com.polluxkart.order.api.UnfinishedOrder;
import com.polluxkart.order.api.UnfinishedOrder.Reason;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.Late.Open;
import com.polluxkart.order.internal.Late.Settled;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.LeavingShopperBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.order.internal.persistence.Replacements;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.order.internal.persistence.ShipRequests;
import com.polluxkart.order.internal.persistence.TrackingCorrections;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.RefundProcessed;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.ShippingApi;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * What a shopper's orders say when the shopper deletes the account (#167), and what becomes of an order afterwards.
 * The account itself is tested in {@code AccountDeletionTest}. The shoppers here have no password and signed in just
 * now, as somebody who came back from Google. The ids are those of docs/design/test/issue-167-account-deletion.md.
 */
@IntegrationTest
class LeavingShoppersTest {

  private static final String DELETION = "/api/v1/me/deletion";
  private static final UserId ADMIN = Cancelling.ADMIN;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private LeavingShoppersApi leaving;
  @Autowired private LeavingShopperBook promises;
  @Autowired private AccountDeletionApi accounts;
  @Autowired private LatePayments latePayments;
  @Autowired private InvoiceApi invoices;

  private Late late;
  private Cancelling cancelling;
  private OrderWalk walk;

  @BeforeEach
  void aShopThatDelivers() {
    late = new Late(shop, people, port);
    cancelling = late.cancelling;
    walk = new OrderWalk(database, transactions, states);
    late.expiring.takeWhatOthersLeft();
  }

  @AfterEach
  void asANewShopHasIt() {
    late.tidyUp();
    TaxSettingsPage.asANewShopHasThem(database);
    RazorpayStandIn.answerAgain();
  }

  // Which orders stand in the way

  /** O1: the page names each order that is not finished, the newest first, and no other. */
  @Test
  void thePageNamesTheOrdersThatAreNotFinished() {
    Person priya = people.shopper(port);
    var shopper = new UserId(priya.id());
    Placed waiting = walk.at(OrderStatus.PENDING_PAYMENT, false, shopper, ADMIN);
    Placed confirmed = walk.at(OrderStatus.CONFIRMED, true, shopper, ADMIN);
    // Online, because a shopper may have only so many open orders in cash.
    Placed packed = walk.at(OrderStatus.PACKED, false, shopper, ADMIN);
    walk.at(OrderStatus.CANCELLED, true, shopper, ADMIN);
    Placed onItsWay = walk.at(OrderStatus.SHIPPED, false, shopper, ADMIN);
    walk.at(OrderStatus.DELIVERED, true, shopper, ADMIN);
    Placed comingBack = walk.at(OrderStatus.RETURN_REQUESTED, true, shopper, ADMIN);
    Placed owed = walk.at(OrderStatus.CANCELLED, false, shopper, ADMIN);
    owe(owed);
    // Somebody else's.
    walk.at(OrderStatus.CONFIRMED, true, new UserId(people.shopper(port).id()), ADMIN);

    JsonNode page = page(priya.browser());

    assertThat(page.required("confirmWith").asString()).isEqualTo("NOTHING_MORE");
    assertThat(ordersOn(page))
        .containsExactly(
            owed.number() + " MONEY_COMING_BACK",
            comingBack.number() + " COMING_BACK",
            onItsWay.number() + " NOT_DELIVERED",
            packed.number() + " NOT_DELIVERED",
            confirmed.number() + " NOT_DELIVERED",
            waiting.number() + " NOT_PAID");
    assertThat(closedUntil(shopper)).as("looking promises nothing").isEqualTo("-infinity");
    assertRefused(delete(priya.browser()), 409, "orders_not_finished");
  }

  /** O2: while an order is not finished nothing is deleted, and the shopper buys on. Then it works. */
  @Test
  void anOrderThatIsNotFinishedKeepsTheAccountAsItIs() {
    Shopper priya = cancelling.shopper();
    Placed order = cancelling.inCash(priya);

    assertRefused(delete(priya.person().browser()), 409, "orders_not_finished");

    assertThat(accountOf(priya.id())).isEqualTo("ACTIVE");
    assertThat(priya.person().browser().get("/api/v1/me").status()).isEqualTo(200);
    assertThat(closedUntil(priya.id())).as("the promise went with the refusal").isEqualTo("-infinity");
    Placed another = cancelling.inCash(priya);
    for (Placed each : List.of(order, another)) {
      assertThat(Cancelling.cancel(priya, each, "CONFIRMED", UUID.randomUUID()).status()).isEqualTo(200);
    }

    assertThat(delete(priya.person().browser()).status()).isEqualTo(204);
    assertThat(accountOf(priya.id())).isEqualTo("DELETED");
    assertThat(cancelling.factsOf(order).status()).isEqualTo("CANCELLED");
  }

  /** O3: money on its way back keeps the account until Razorpay says that it was sent. */
  @Test
  void moneyOnItsWayBackKeepsTheAccountUntilItIsThere() {
    Person priya = people.shopper(port);
    Placed order = walk.at(OrderStatus.CANCELLED, false, new UserId(priya.id()), ADMIN);
    owe(order);
    assertRefused(delete(priya.browser()), 409, "orders_not_finished");

    database.update("UPDATE orders.refunds_heard SET processed_at = now() WHERE order_id = ?", order.id().value());

    assertThat(delete(priya.browser()).status()).isEqualTo(204);
  }

  // An order and the deletion at the same moment

  /** O4: the order was first. The deletion waits until it is saved, sees it, and is refused. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anOrderThatIsBeingSavedIsSeen(boolean orderedBefore) throws Exception {
    Person priya = people.shopper(port);
    var shopper = new UserId(priya.id());
    if (orderedBefore) {
      addRowOf(shopper);
    }
    try (var threads = Executors.newSingleThreadExecutor()) {
      var waiting = new ArrayList<Future<Answer>>();

      walk.placedWhile(
          false,
          shopper,
          () -> {
            waiting.add(threads.submit(() -> delete(priya.browser())));
            await().until(() -> waitingForALock() == 1);
          });

      assertRefused(waiting.getFirst().get(20, TimeUnit.SECONDS), 409, "orders_not_finished");
    }
    assertThat(accountOf(shopper)).isEqualTo("ACTIVE");
    assertThat(closedUntil(shopper)).isEqualTo("-infinity");
  }

  /** O4, the other way round: the promise is being given. The order waits until it is there, and is refused. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anOrderWaitsForAPromiseThatIsBeingGiven(boolean orderedBefore) throws Exception {
    var shopper = new UserId(people.shopper(port).id());
    if (orderedBefore) {
      addRowOf(shopper);
    }
    try (var threads = Executors.newSingleThreadExecutor()) {
      var waiting = new ArrayList<Future<Placed>>();

      new TransactionTemplate(transactions)
          .executeWithoutResult(
              status -> {
                promises.close(shopper, Duration.ofMinutes(10));
                waiting.add(threads.submit(() -> walk.placed(false, shopper)));
                await().until(() -> waitingForALock() == 1);
              });

      assertThatThrownBy(() -> waiting.getFirst().get(20, TimeUnit.SECONDS))
          .hasMessageContaining("orders_not_of_a_leaving_shopper");
    }
    assertThat(leaving.unfinishedOf(shopper)).isEmpty();
  }

  /** O5: the deletion was first. The order is refused, and its stock and its coupon go back. */
  @Test
  void noOrderBeginsWhileTheAccountIsBeingDeleted() {
    Shopper priya = cancelling.shopper();
    Browser browser = priya.person().browser();
    leaving.letGo(priya.id());
    int free = cancelling.free();
    add(browser, cancelling.sku(), 1);
    long total = totalOf(browser, priya.home(), "ONLINE");

    Answer refused = place(browser, UUID.randomUUID().toString(), priya.home(), "ONLINE", total);

    assertRefused(refused, 409, "account_being_deleted");
    assertThat(cancelling.free()).as("the unit went back").isEqualTo(free);
    assertThat(leaving.unfinishedOf(priya.id())).isEmpty();
    assertThatThrownBy(() -> cancelling.waitingWithCoupon(priya)).hasMessageContaining("account_being_deleted");
    assertThat(
            database.queryForList(
                "SELECT status FROM promotion.coupon_redemptions WHERE user_id = ?", String.class, priya.id().value()))
        .as("the coupon can be used again")
        .doesNotContain("HELD", "USED");

    // The server died before it deleted the account: the promise ends by itself, and they buy as before.
    database.update(
        "UPDATE orders.leaving_shoppers SET closed_until = now() - interval '1 second' WHERE user_id = ?",
        priya.id().value());
    long totalNow = totalOf(browser, priya.home(), "ONLINE");
    assertThat(place(browser, UUID.randomUUID().toString(), priya.home(), "ONLINE", totalNow).status()).isEqualTo(201);
  }

  /** O6: a real race over HTTP. Whoever wins, an account that is gone never has an order under way. */
  @Test
  void anOrderAndTheDeletionAtTheSameMoment() throws Exception {
    int free = cancelling.free();
    int kept = 0;
    for (int round = 0; round < 12; round++) {
      Shopper priya = cancelling.shopper();
      Browser buying = people.anotherDevice(priya.person(), port);
      add(buying, cancelling.sku(), 1);
      long total = totalOf(buying, priya.home(), "ONLINE");
      // The page got its token before, so that both begin with the request that matters.
      var gate = new CyclicBarrier(2);
      Answer order;
      Answer deletion;
      try (var threads = Executors.newFixedThreadPool(2)) {
        Future<Answer> placing =
            threads.submit(
                () -> {
                  gate.await();
                  return place(buying, UUID.randomUUID().toString(), priya.home(), "ONLINE", total);
                });
        Future<Answer> deleting =
            threads.submit(
                () -> {
                  gate.await();
                  return delete(priya.person().browser());
                });
        order = placing.get(30, TimeUnit.SECONDS);
        deletion = deleting.get(30, TimeUnit.SECONDS);
      }

      String both = "round %d: order %s %s, deletion %s %s"
          .formatted(round, order.status(), order.code(), deletion.status(), deletion.code());
      if (order.status() == 201) {
        kept++;
        assertThat(deletion.code()).as(both).isEqualTo("orders_not_finished");
        assertThat(accountOf(priya.id())).as(both).isEqualTo("ACTIVE");
      } else {
        assertThat(deletion.status()).as(both).isEqualTo(204);
        assertThat(order.status()).as(both).isIn(401, 404, 409);
        assertThat(accountOf(priya.id())).as(both).isEqualTo("DELETED");
        assertThat(leaving.unfinishedOf(priya.id())).as(both).isEmpty();
      }
    }
    assertThat(cancelling.free()).as("only the orders that were placed hold a unit").isEqualTo(free - kept);
  }

  /** O7: the promise in the table: it only gets longer, belongs to one shopper, and the shop cannot remove it. */
  @Test
  void thePromiseOnlyGetsLonger() {
    var priya = new UserId(people.shopper(port).id());
    var rahul = new UserId(people.shopper(port).id());
    database.update(
        "INSERT INTO orders.leaving_shoppers (user_id, closed_until) VALUES (?, now() + interval '1 hour')",
        priya.value());
    String longer = closedUntil(priya);

    leaving.letGo(priya);
    assertThat(closedUntil(priya)).isEqualTo(longer);
    leaving.letGo(rahul);
    assertThat(
            database.queryForObject(
                "SELECT closed_until - now() BETWEEN interval '9 minutes' AND interval '10 minutes'"
                    + " FROM orders.leaving_shoppers WHERE user_id = ?",
                Boolean.class,
                rahul.value()))
        .isTrue();

    assertThatThrownBy(() -> walk.placed(false, priya)).hasMessageContaining("orders_not_of_a_leaving_shopper");
    assertThatThrownBy(() -> walk.placed(true, priya)).hasMessageContaining("orders_not_of_a_leaving_shopper");
    walk.placed(true, new UserId(people.shopper(port).id()));
    assertThatThrownBy(() -> database.update("DELETE FROM orders.leaving_shoppers"))
        .hasMessageContaining("permission denied");
  }

  // Money that comes after the account is gone

  /** L1: the shop had cancelled the order, the account is gone, and then the bank says that the payment worked. */
  @Test
  void aLatePaymentOfADeletedAccountGoesBack() {
    Shopper priya = late.shopper();
    Open open = late.open(priya);
    Placed order = open.order();
    late.ranOut(order);
    assertThat(delete(priya.person().browser()).status()).isEqualTo(204);
    int free = cancelling.free();
    List<String> emails = late.emailKindsOf(order);

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("ACCOUNT_DELETED", List.of(late.totalOf(order) + " PROCESSED PAID_LATE"), 0));
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(cancelling.free()).as("no unit is held for nobody").isEqualTo(free);
    assertThat(late.reservationsOf(attempt)).isZero();
    assertThat(late.emailKindsOf(order)).as("nobody is written to").isEqualTo(emails);
    assertThat(failedEventsOf(order)).isEmpty();
  }

  /**
   * L2: the payment comes between the promise and the deletion. It may not bring the order back then, so its event
   * fails, and the next try finds no account and gives back both the money and the units that the first one held.
   */
  @Test
  void aLatePaymentInTheMiddleOfTheDeletionEndsTheSame() {
    Shopper priya = late.shopper();
    Open open = late.open(priya);
    Placed order = open.order();
    late.ranOut(order);
    int free = cancelling.free();
    leaving.letGo(priya.id());

    late.pays(open);

    UUID attempt = late.attemptOf(order, 1);
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
    assertThat(late.settledOf(attempt)).isEqualTo(new Settled(null, List.of(), 0));
    assertThat(cancelling.free()).as("the first try held a unit").isEqualTo(free - 1);

    accounts.delete(priya.id());
    latePayments.settle(late.capturedOf(order, attempt));

    assertThat(late.settledOf(attempt))
        .isEqualTo(new Settled("ACCOUNT_DELETED", List.of(late.totalOf(order) + " PROCESSED PAID_LATE"), 0));
    assertThat(cancelling.free()).as("and gave it back").isEqualTo(free);
    assertThat(late.statusOf(order)).isEqualTo("CANCELLED");
  }

  /** L3: the partner of L1: the payment was first, so the order came back, and the account stays with it. */
  @Test
  void aLatePaymentBeforeTheDeletionKeepsTheAccount() {
    Shopper priya = late.shopper();
    Open open = late.open(priya);
    late.ranOut(open.order());
    late.pays(open);
    assertThat(late.statusOf(open.order())).isEqualTo("CONFIRMED");

    assertRefused(delete(priya.person().browser()), 409, "orders_not_finished");
    assertThat(leaving.unfinishedOf(priya.id()))
        .containsExactly(new UnfinishedOrder(open.order().number(), Reason.NOT_DELIVERED));
  }

  // Afterwards

  /** A1: a delivered order, shipped through the shop with its real invoice, stays as it is, to the last byte. */
  @Test
  void aDeliveredOrderKeepsItsInvoice() {
    var shipping = new Shipping(shop, cancelling, people.admin(port));
    Shopper priya = cancelling.shopper();
    Placed order = shipping.packedInCash(priya);
    Shipping.assertShipped(shipping.ship(order, shipping.courier(), "AWB 167", UUID.randomUUID()), order);
    assertRefused(delete(priya.person().browser()), 409, "orders_not_finished");
    Person admin = people.admin(port);
    Delivering.assertDelivered(
        Delivering.deliver(admin, order.number(), "SHIPPED", UUID.randomUUID().toString()), order);
    cancelling.paying.awaitListeners();
    Browser browser = priya.person().browser();
    byte[] invoice = browser.download("/api/v1/orders/" + order.number() + "/invoice");
    String before = rowsOf(order);

    assertThat(delete(browser).status()).isEqualTo(204);

    assertThat(rowsOf(order)).isEqualTo(before).contains("Priya Sharma", "9876543210");
    Answer ordersPage = admin.browser().get("/api/v1/admin/orders/" + order.number());
    assertThat(ordersPage.status()).isEqualTo(200);
    String invoiceNumber = Checkout.JSON.readTree(ordersPage.body()).required("invoiceNumber").asString();
    assertThat(admin.browser().download("/api/v1/admin/invoices/" + invoiceNumber + "/pdf")).isEqualTo(invoice);
    assertRefused(browser.get("/api/v1/orders/" + order.number()), 401, "unauthenticated");

    // The courier pays the shop a week later, and that needs no account.
    Delivering.assertCollected(
        Delivering.recordCash(admin, order.number(), UUID.randomUUID().toString()), order);
  }

  /** A2: every listener of order that writes to the shopper, with an event that reaches it after the deletion. */
  @Test
  void anEmailAboutAnOrderOfADeletedAccountIsNotWritten() {
    Person priya = people.shopper(port);
    var shopper = new UserId(priya.id());
    Placed cash = walk.placed(true, shopper);
    Placed online = walk.placed(false, shopper);
    // Past the orders on purpose: only a listener that is late meets an order of nobody.
    accounts.delete(shopper);
    await()
        .untilAsserted(
            () ->
                assertThat(
                        database.queryForObject(
                            "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
                            Integer.class,
                            "identity.account_deleted/" + shopper.value()))
                    .as("the last email of the account")
                    .isOne());
    var book = shop.getBean(OrderBook.class);
    var shoppers = shop.getBean(ShoppersApi.class);
    var inventory = shop.getBean(InventoryApi.class);
    var notification = shop.getBean(NotificationApi.class);
    int before = emails();
    Instant now = Instant.now();

    var emails = new OrderEmails(book, shoppers, notification);
    emails.on(new OrderPlaced(cash.id(), cash.number(), shopper, now));
    emails.on(new OrderConfirmed(online.id(), online.number(), shopper, now));
    emails.on(new RefundProcessed(online.id(), UUID.randomUUID(), UUID.randomUUID(), new Money(100), now));
    new ShippedOrders(book, shop.getBean(ShippingApi.class), invoices, shoppers, notification)
        .tell(new OrderShipped(cash.id(), cash.number(), shopper, now));
    new DeliveredOrders(book, shop.getBean(ShipRequests.class), shop.getBean(ShippingApi.class), shoppers, notification)
        .tell(new OrderDelivered(cash.id(), cash.number(), shopper, now, DeliveryDays.dayOf(now)));
    new ExpiredOrders(book, inventory, shoppers, notification)
        .tell(new PaymentRanOut(online.id(), new ReservationId(UUID.randomUUID()), true));
    new CancelledOrders(
            book, shop.getBean(LatePaymentBook.class), inventory, shop.getBean(PaymentApi.class), shoppers, notification)
        .tell(
            new OrderCancelled(cash.id(), cash.number(), shopper, now, "CONFIRMED", UUID.randomUUID(), "SHOPPER"));
    new SentBackOrders(
            book,
            shop.getBean(LatePaymentBook.class),
            shop.getBean(SentBackLines.class),
            shop.getBean(ShippingApi.class),
            invoices,
            inventory,
            shop.getBean(PaymentApi.class),
            shoppers,
            notification)
        .tell(new OrderSentBack(online.id(), online.number(), shopper, now));
    // F6 of #401, paid online and in cash.
    var returned =
        new ReturnedOrders(
            book,
            shop.getBean(LatePaymentBook.class),
            shop.getBean(ReturnedLines.class),
            invoices,
            inventory,
            shop.getBean(PaymentApi.class),
            shoppers,
            notification);
    returned.tell(new OrderReturned(online.id(), online.number(), shopper, now));
    returned.tell(new OrderReturned(cash.id(), cash.number(), shopper, now));
    // A2 of #403: a return accepted with a replacement.
    new ReplacementsDue(
            book,
            shop.getBean(ReturnedLines.class),
            shop.getBean(Replacements.class),
            inventory,
            shoppers,
            notification)
        .tell(new OrderReplacementDue(cash.id(), cash.number(), shopper, now));
    // E3 of #435: the replacement left, and was delivered.
    var replacing =
        new ReplacementsShipped(
            book,
            shop.getBean(ReplacementShipRequests.class),
            shop.getBean(ShippingApi.class),
            invoices,
            shoppers,
            notification);
    replacing.tell(new OrderReplacementShipped(cash.id(), cash.number(), shopper, now));
    replacing.tell(new OrderReplaced(cash.id(), cash.number(), shopper, now, DeliveryDays.dayOf(now)));
    // F3 of #402: the cash of a returned order paid back.
    new PaidBackCash(
            book,
            shop.getBean(CashPaybackBook.class),
            shop.getBean(CashPaybacks.class),
            shoppers,
            notification)
        .tell(new CashPaidBack(cash.id()));
    // F2 of #453: the right tracking number of a parcel on its way. The listener asks for the account first.
    new CorrectedTrackingNumbers(
            book,
            shop.getBean(TrackingCorrections.class),
            shop.getBean(AdminTrackingCorrections.class),
            shoppers,
            notification)
        .tell(new TrackingNumberCorrected(cash.id(), UUID.randomUUID()));

    assertThat(emails()).isEqualTo(before);
  }

  // Helpers.

  private static Answer delete(Browser browser) {
    var form = new HashMap<String, Object>();
    form.put("currentPassword", null);
    return browser.post(DELETION, form);
  }

  private static JsonNode page(Browser browser) {
    Answer answer = browser.get(DELETION);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return Checkout.JSON.readTree(answer.body());
  }

  private static List<String> ordersOn(JsonNode page) {
    var orders = new ArrayList<String>();
    page.required("orders")
        .forEach(order -> orders.add(order.required("number").asString() + " " + order.required("reason").asString()));
    return orders;
  }

  /** The row that a shopper's first order leaves behind. The locks work differently before it is there. */
  private void addRowOf(UserId shopper) {
    database.update("INSERT INTO orders.leaving_shoppers (user_id) VALUES (?)", shopper.value());
  }

  private static void assertRefused(Answer answer, int status, String code) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(status);
    assertThat(answer.code()).as(answer.body()).isEqualTo(code);
  }

  /** The shop asked Razorpay to send money of the order back, and has not heard that it was sent. */
  private void owe(Placed order) {
    database.update(
        "INSERT INTO orders.refunds_heard (refund_id, order_id, amount_paise) VALUES (?, ?, 100)",
        UUID.randomUUID(),
        order.id().value());
  }

  private String accountOf(UserId shopper) {
    return database.queryForObject("SELECT status FROM identity.users WHERE id = ?", String.class, shopper.value());
  }

  private String closedUntil(UserId shopper) {
    return database.queryForObject(
        "SELECT closed_until::text FROM orders.leaving_shoppers WHERE user_id = ?", String.class, shopper.value());
  }

  private int waitingForALock() {
    return database.queryForObject(
        "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'",
        Integer.class);
  }

  private int emails() {
    return database.queryForObject("SELECT count(*) FROM notification.email_outbox", Integer.class);
  }

  private List<String> failedEventsOf(Placed order) {
    return database.queryForList(
        "SELECT listener_id FROM platform.event_publication WHERE status = 'FAILED' AND serialized_event LIKE ?",
        String.class,
        "%" + order.id().value() + "%");
  }

  private String rowsOf(Placed order) {
    var rows = new ArrayList<String>();
    for (String sql :
        List.of(
            "SELECT o::text FROM orders.orders o WHERE id = ?",
            "SELECT i::text FROM orders.order_items i WHERE order_id = ? ORDER BY position",
            "SELECT h::text FROM orders.order_status_history h WHERE order_id = ? ORDER BY at, id",
            "SELECT i::text FROM invoice.invoices i WHERE order_id = ?",
            "SELECT p::text FROM invoice.invoice_pdfs p JOIN invoice.invoices i ON i.id = p.invoice_id WHERE order_id = ?",
            "SELECT s::text FROM shipping.shipments s WHERE order_id = ?")) {
      List<String> found = database.queryForList(sql, String.class, order.id().value());
      assertThat(found).as(sql).isNotEmpty();
      rows.addAll(found);
    }
    return String.join("\n", rows);
  }
}
