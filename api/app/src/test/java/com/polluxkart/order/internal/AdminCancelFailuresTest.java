package com.polluxkart.order.internal;

import static com.polluxkart.order.internal.Cancelling.assertCancelled;
import static com.polluxkart.order.internal.Cancelling.cancelAsAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.Cancelling.Facts;
import com.polluxkart.order.internal.Cancelling.Paid;
import com.polluxkart.order.internal.Cancelling.Shopper;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.internal.RefundJob;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

/**
 * What follows an admin's cancel (#153) when something fails after the cancel is saved, or comes twice. The refund is
 * never lost and never made twice. The payment that refuses is that of the shopper's own tests, so that both classes
 * share one running shop. The ids are those of docs/design/test/issue-153-admin-cancels-with-refund.md.
 */
@IntegrationTest
@Import(ShopperCancelFailuresTest.Doubles.class)
class AdminCancelFailuresTest {

  private static final String NOTE = "Checked by a failure.";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;
  @Autowired private FailedEventPublications failed;

  private Cancelling cancelling;
  private Shopper shopper;
  private Person admin;
  private RefundJob job;

  /** The listeners of a cancel, called here on the test's own thread, as a second delivery of their event. */
  private CancelledOrders listeners;

  @BeforeEach
  void aShopperAnAdminAndAJobThatTookWhatOthersLeft() {
    cancelling = new Cancelling(shop, people, port);
    shopper = cancelling.shopper();
    admin = people.admin(port);
    job = new RefundJob(shop);
    job.takeWhatOthersLeft();
    listeners =
        new CancelledOrders(
            shop.getBean(OrderBook.class),
            shop.getBean(LatePaymentBook.class),
            shop.getBean(InventoryApi.class),
            shop.getBean(PaymentApi.class),
            shop.getBean(ShoppersApi.class),
            shop.getBean(NotificationApi.class));
  }

  @AfterEach
  void mended() {
    ShopperCancelFailuresTest.REFUSALS.set(0);
    RazorpayStandIn.answerAgain();
    job.mendAll();
    cancelling.tidyUp();
  }

  /** F1: the refund fails after the cancel is saved: the cancel stands, and the refund comes when it is tried again. */
  @Test
  void aRefundThatFailedAfterTheCancelIsMadeWhenItIsTriedAgain() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    ShopperCancelFailuresTest.REFUSALS.set(1);

    assertCancelled(cancel(order), order);

    Facts waiting = cancelling.factsOf(order);
    assertThat(waiting)
        .isEqualTo(
            new Facts(
                "CANCELLED",
                "CAPTURED",
                "RELEASED",
                List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CONFIRMED SYSTEM", "CONFIRMED CANCELLED ADMIN"),
                List.of(),
                1));
    assertThat(statusOf("order.refund_cancelled_order", order)).as("kept to be tried again").isEqualTo("FAILED");
    assertThat(ShopperCancelFailuresTest.REFUSALS.get()).isZero();

    // As the job event_retry hands it to its listener again.
    UUID event = publicationOf("order.refund_cancelled_order", order);
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withMinAge(Duration.ZERO)
            // It takes the oldest ones first and filters after that, and other tests leave many behind.
            .withBatchSize(Integer.MAX_VALUE)
            .withFilter(publication -> publication.getIdentifier().equals(event)));
    await()
        .atMost(Duration.ofSeconds(20))
        .until(() -> "COMPLETED".equals(statusOf("order.refund_cancelled_order", order)));

    long total = totalOf(order);
    assertThat(cancelling.factsOf(order))
        .isEqualTo(
            new Facts(
                "CANCELLED", "REFUNDED", "RELEASED", waiting.moves(), List.of(total + " PROCESSED CANCELLED"), 1));
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
    assertThat(cancelling.refundKeysOf(order))
        .containsExactly(CancelledOrders.keyOf(cancelling.cancelOf(order), paid.attempt()));
  }

  /** F2: the refund's event comes twice: the same refund, and Razorpay is asked once. */
  @Test
  void aRefundsEventThatComesTwiceMakesOneRefund() {
    Paid paid = cancelling.paid(shopper);
    Placed order = paid.order();
    assertCancelled(cancel(order), order);
    Facts cancelled = cancelling.factsOf(order);

    listeners.refund(eventOf(order));

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.refunds()).hasSize(1);
    assertThat(RazorpayStandIn.refunds(paid.razorpayPayment())).hasSize(1);
  }

  /** F3, F4: the release's event and the email's event come twice: the unit goes back once, and one email. */
  @Test
  void theReleaseAndTheEmailThatComeTwiceHappenOnce() {
    Placed order = cancelling.inCash(shopper);
    cancelling.pack(order);
    assertCancelled(cancelAsAdmin(admin, order.number(), "PACKED", "SUSPECTED_FRAUD", NOTE, key()), order);
    Facts cancelled = cancelling.factsOf(order);
    int held = cancelling.held();
    int movements = releasesOf(order);

    listeners.release(eventOf(order));
    listeners.tell(eventOf(order));

    assertThat(cancelling.factsOf(order)).isEqualTo(cancelled);
    assertThat(cancelled.emails()).isOne();
    assertThat(cancelling.held()).isEqualTo(held);
    assertThat(releasesOf(order)).isEqualTo(movements).isOne();
    assertThat(cancelling.emailOf(order).text())
        .startsWith("We are sorry: we have cancelled order " + order.number() + ", because we could not confirm it.")
        .doesNotContain(NOTE, "fraud");
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private Answer cancel(Placed order) {
    return cancelAsAdmin(admin, order.number(), "CONFIRMED", "OUT_OF_STOCK", NOTE, key());
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  /** The event of the order's cancel, as the listeners got it. */
  private OrderCancelled eventOf(Placed order) {
    UUID move = cancelling.cancelOf(order);
    var row =
        database.queryForMap("SELECT from_status, at FROM orders.order_status_history WHERE id = ?", move);
    Instant at = ((Timestamp) row.get("at")).toInstant();
    return new OrderCancelled(
        order.id(), order.number(), order.shopper(), at, (String) row.get("from_status"), move, "ADMIN");
  }

  private UUID publicationOf(String listener, Placed order) {
    return database.queryForObject(
        "SELECT id FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        UUID.class,
        listener,
        "%" + order.id().value() + "%");
  }

  private String statusOf(String listener, Placed order) {
    return database.queryForObject(
        "SELECT status FROM platform.event_publication WHERE id = ?", String.class, publicationOf(listener, order));
  }

  private int releasesOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_movements WHERE order_id = ? AND reason = 'RELEASE'",
        Integer.class,
        order.id().value());
  }

  private long totalOf(Placed order) {
    return database.queryForObject(
        "SELECT total_paise FROM orders.orders WHERE id = ?", Long.class, order.id().value());
  }
}
