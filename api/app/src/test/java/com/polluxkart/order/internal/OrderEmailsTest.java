package com.polluxkart.order.internal;

import static com.polluxkart.order.Checkout.add;
import static com.polluxkart.order.Checkout.address;
import static com.polluxkart.order.Checkout.idOf;
import static com.polluxkart.order.Checkout.place;
import static com.polluxkart.order.Checkout.placed;
import static com.polluxkart.order.Checkout.totalOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.internal.WrittenEmails;
import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The emails of an order, read back from the real outbox and opened with the shop's own key, so a test sees exactly
 * what will be sent. The job that sends is off in tests, so each email waits there. The ids are those of the test
 * plan, docs/design/test/issue-135-order-confirmation.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class OrderEmailsTest {

  /** Pincodes that no other test uses: 390000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(390_000);

  private static final UserId ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private ApplicationContext shop;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private OrderStates states;
  @Autowired private OrderBook book;
  @Autowired private ShoppersApi shoppers;
  @Autowired private NotificationApi notification;

  /**
   * The listener itself, called straight. The shop's own is behind a proxy that runs it later on another thread, so a
   * test that calls it there could not tell when it is done.
   */
  private OrderEmails emails;

  private WrittenEmails outbox;
  private Store store;
  private String black;
  private String cover;
  private Person shopper;
  private Browser browser;
  private String lucknow;

  @BeforeEach
  void aShopThatDeliversInCashAndAShopper() {
    asANewShopHasIt();
    outbox = new WrittenEmails(shop);
    emails = new OrderEmails(book, shoppers, notification);
    store = new Store(people.admin(port).browser(), database);
    black = store.phone("Galaxy A56").get(0);
    cover = store.cover("Clear Case");
    store.receive(black, 20);
    store.receive(cover, 20);
    shopper = people.shopper(port);
    browser = shopper.browser();
    lucknow = String.valueOf(NEXT.getAndAdd(10));
    directory.importDirectory(Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95"));
    areas.add(
        ADMIN, Areas.inDays("Uttar Pradesh", Areas.states(IndianState.UTTAR_PRADESH), 2, 4, true), AreaPlace.FIRST);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
    Areas.asANewShopHasThem(database);
  }

  /** E1: a cash order placed as the checkout page places it. */
  @Test
  void aCashOrderGetsOneEmailWithEverythingItHolds() {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");
    UUID id = idOf(database, number);
    awaitListeners();

    String key = "order.order_placed/" + id;
    assertThat(outbox.rowsOf(key))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.get("template")).isEqualTo("order-placed");
              assertThat(row.get("status")).isEqualTo("PENDING");
            });
    OutgoingEmail email = outbox.of(key);
    assertThat(email.to().value()).isEqualTo(emailOf(shopper));
    assertThat(email.subject()).isEqualTo("Your order " + number + " is placed");
    assertThat(email.text())
        .contains("Your order number is " + number + ". You pay ₹29,999 in cash when the parcel comes.")
        .contains("We deliver it in 2 to 4 days.")
        .contains("\n- Samsung Galaxy A56, Black: 1 at ₹29,999 each, ₹29,999\n")
        .contains("\n1 item: ₹29,999\nDelivery: Free\nTotal: ₹29,999\nInclusive of GST: CGST ")
        .contains("\nPriya Sharma\nFlat 4B, Lotus Apartments\nNext to the post office\nSomewhere " + lucknow)
        .contains("\nUttar Pradesh\nPhone 98765 43210\n")
        .contains("/account/orders/" + number + "\n")
        .doesNotContain("/confirmation")
        .doesNotContain("Cash on Delivery fee", "Discount");
    assertThat(email.html()).contains(">Thank you, your order is placed</h1>", ">Galaxy A56, Black</span>");
  }

  /** E2: each email holds its own order and nothing of another shopper's. */
  @Test
  void anEmailHoldsNoOtherOrder() {
    Person other = people.shopper(port);
    add(other.browser(), cover, 1);
    String theirs = placedBy(other.browser(), "CASH_ON_DELIVERY", "Elsewhere Lane");
    add(browser, black, 1);
    String mine = placedBy(browser, "CASH_ON_DELIVERY");
    awaitListeners();

    OutgoingEmail toMe = outbox.of("order.order_placed/" + idOf(database, mine));
    OutgoingEmail toThem = outbox.of("order.order_placed/" + idOf(database, theirs));

    assertThat(toMe.to().value()).isEqualTo(emailOf(shopper));
    assertThat(toThem.to().value()).isEqualTo(emailOf(other));
    assertThat(toMe.text() + toMe.html()).contains(mine, "Galaxy A56").doesNotContain(theirs, "Clear Case", "Elsewhere");
    assertThat(toThem.text() + toThem.html())
        .contains(theirs, "Clear Case", "Elsewhere Lane")
        .doesNotContain(mine, "Galaxy A56", "Lotus");
  }

  /** E3: an order paid online waits for its payment, and gets no email for that. */
  @Test
  void anOrderPaidOnlineGetsNoEmailWhileItWaitsForItsPayment() {
    add(browser, black, 1);
    UUID id = idOf(database, placedBy(browser, "ONLINE"));
    awaitListeners();

    assertThat(
            database.queryForObject(
                """
                SELECT status FROM platform.event_publication
                 WHERE listener_id = 'order.order_placed_email' AND serialized_event LIKE ?
                """,
                String.class,
                "%" + id + "%"))
        .as("the listener ran")
        .isEqualTo("COMPLETED");
    assertThat(outbox.rowsOf("order.order_placed/" + id)).isEmpty();
    assertThat(outbox.rowsOf("order.payment_confirmed/" + id)).isEmpty();
  }

  /** E4: the event of a cash order comes again, as it does after a crash. */
  @Test
  void anEventThatComesAgainWritesNoSecondEmail(CapturedOutput output) {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");
    UUID id = idOf(database, number);
    awaitListeners();
    String key = "order.order_placed/" + id;
    Object first = outbox.rowsOf(key).getFirst().get("id");

    new TransactionTemplate(transactions)
        .executeWithoutResult(
            open ->
                events.publishEvent(
                    new OrderPlaced(new OrderId(id), number, new UserId(shopper.id()), Instant.now())));
    awaitListeners();

    assertThat(outbox.rowsOf(key)).singleElement().satisfies(row -> assertThat(row.get("id")).isEqualTo(first));
    assertThat(Logs.withEvent(output, "email_repeated"))
        .anySatisfy(line -> assertThat(line.path("emailKey").asString()).isEqualTo(key));
  }

  /**
   * E5: ten listeners of one order at once, over five rounds. Each order is written as placing writes it, without its
   * event, so the first email of each round is one of the ten.
   */
  @Test
  void tenListenersAtOnceWriteOneEmail() throws Exception {
    var walk = new OrderWalk(database, transactions, states);
    try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
      for (int round = 1; round <= 5; round++) {
        // A new shopper with an account each round, so each email has its own address.
        Person buyer = people.shopper(port);
        OrderWalk.Placed order = walk.placed(true, new UserId(buyer.id()));
        var event = new OrderPlaced(order.id(), order.number(), order.shopper(), Instant.now());
        var start = new CountDownLatch(1);
        var calls = new ArrayList<CompletableFuture<Void>>();
        for (int listener = 0; listener < 10; listener++) {
          calls.add(
              CompletableFuture.runAsync(
                  () -> {
                    try {
                      start.await();
                    } catch (InterruptedException e) {
                      Thread.currentThread().interrupt();
                    }
                    emails.on(event);
                  },
                  threads));
        }
        start.countDown();
        CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);

        String key = "order.order_placed/" + order.id().value();
        assertThat(outbox.rowsOf(key)).as("round %d: one email, not one for each listener", round).hasSize(1);
        assertThat(outbox.of(key).to().value()).isEqualTo(emailOf(buyer));
      }
    }
  }

  /** E6: an online order moves to confirmed, as E13 will move it when a payment is verified. */
  @Test
  void aPaymentThatIsConfirmedGetsOneEmail() {
    Person buyer = people.shopper(port);
    OrderWalk.Placed order = new OrderWalk(database, transactions, states).placed(false, new UserId(buyer.id()));
    String key = "order.payment_confirmed/" + order.id().value();

    states.move(
        new Move(
            order.id(), OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, Mover.shop(), null, UUID.randomUUID()));
    awaitListeners();
    emails.on(new OrderConfirmed(order.id(), order.number(), order.shopper(), Instant.now()));

    assertThat(outbox.rowsOf(key))
        .as("one email, though the listener got the event once more")
        .singleElement()
        .satisfies(row -> assertThat(row.get("template")).isEqualTo("payment-confirmed"));
    OutgoingEmail email = outbox.of(key);
    assertThat(email.to().value()).isEqualTo(emailOf(buyer));
    assertThat(email.subject()).isEqualTo("We have your payment for order " + order.number());
    assertThat(email.text())
        .startsWith("We have your payment of ₹29,999 for order " + order.number() + ". We deliver it in 2 to 4 days.")
        .contains("\n- Samsung Galaxy A56, Black: 1 at ₹29,999 each, ₹29,999\n")
        .doesNotContain("in cash");
    assertThat(outbox.rowsOf("order.order_placed/" + order.id().value())).isEmpty();
  }

  /**
   * E6b: only an order that came back from a cancel says that its payment came late (#144): one that was confirmed and
   * cancelled after, whose email may be written late, does not.
   */
  @Test
  void onlyAnOrderThatCameBackSaysSo() {
    OrderWalk walk = new OrderWalk(database, transactions, states);
    UserId buyer = new UserId(people.shopper(port).id());
    OrderWalk.Placed cancelledAfter = walk.placed(false, buyer);
    states.move(
        new Move(
            cancelledAfter.id(),
            OrderStatus.PENDING_PAYMENT,
            OrderStatus.CONFIRMED,
            Mover.shop(),
            null,
            UUID.randomUUID()));
    states.move(
        new Move(
            cancelledAfter.id(),
            OrderStatus.CONFIRMED,
            OrderStatus.CANCELLED,
            Mover.admin(ADMIN),
            "Checked by E6b.",
            UUID.randomUUID()));
    OrderWalk.Placed cameBack = walk.placed(false, buyer);
    states.move(
        new Move(
            cameBack.id(), OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED, Mover.shop(), null, UUID.randomUUID()));
    states.move(
        new Move(cameBack.id(), OrderStatus.CANCELLED, OrderStatus.CONFIRMED, Mover.shop(), null, UUID.randomUUID()));
    awaitListeners();

    assertThat(OrderEmails.cameBack(book.shown(cancelledAfter.id()).orElseThrow())).isFalse();
    assertThat(OrderEmails.cameBack(book.shown(cameBack.id()).orElseThrow())).isTrue();
  }

  /** E7: a fee for cash is its own line, and the total holds it. */
  @Test
  void aFeeForCashIsItsOwnLine() {
    database.update("UPDATE orders.cash_rule SET fee_paise = 4900");
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");
    awaitListeners();

    OutgoingEmail email = outbox.of("order.order_placed/" + idOf(database, number));

    assertThat(email.text())
        .contains("You pay ₹30,048 in cash when the parcel comes.")
        .contains("\n1 item: ₹29,999\nDelivery: Free\nCash on Delivery fee: ₹49\nTotal: ₹30,048\n");
    assertThat(email.html()).contains(">Cash on Delivery fee</td>", ">₹49</td>");
  }

  /** E8: nothing of the shopper or of the email in the logs. */
  @Test
  void nothingPersonalIsLogged(CapturedOutput output) {
    add(browser, black, 1);
    String number = placedBy(browser, "CASH_ON_DELIVERY");
    awaitListeners();
    OutgoingEmail email = outbox.of("order.order_placed/" + idOf(database, number));

    assertThat(email.text()).contains("Priya Sharma");
    Logs.assertNeverMention(
        output,
        emailOf(shopper),
        "Priya Sharma",
        "Lotus Apartments",
        "9876543210",
        "in cash when the parcel comes",
        "What you ordered");
  }

  /** Places the cart to a new address in Lucknow, and returns the order's number. */
  private String placedBy(Browser buyer, String paymentMethod) {
    String home = address(buyer, "UTTAR_PRADESH", lucknow);
    long total = totalOf(buyer, home, paymentMethod);
    return placed(place(buyer, UUID.randomUUID().toString(), home, paymentMethod, total)).required("number").asString();
  }

  /** The same, to an address whose first line is this. */
  private String placedBy(Browser buyer, String paymentMethod, String line1) {
    var form = com.polluxkart.order.Checkout.addressForm("UTTAR_PRADESH", lucknow, line1);
    var answer = buyer.post("/api/v1/me/addresses", form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    String home = com.polluxkart.order.Checkout.JSON.readTree(answer.body()).required("id").asString();
    long total = totalOf(buyer, home, paymentMethod);
    return placed(place(buyer, UUID.randomUUID().toString(), home, paymentMethod, total)).required("number").asString();
  }

  private String emailOf(Person person) {
    return database.queryForObject("SELECT email FROM identity.users WHERE id = ?", String.class, person.id());
  }

  private void awaitListeners() {
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                database.queryForObject(
                    """
                    SELECT count(*) = 0 FROM platform.event_publication
                     WHERE listener_id LIKE 'order.%' AND status NOT IN ('COMPLETED', 'FAILED')
                    """,
                    Boolean.class));
  }
}
