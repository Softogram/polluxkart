package com.polluxkart.order.internal;

import com.polluxkart.MovableClock;
import com.polluxkart.People;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.internal.OrderWalk.Placed;
import com.polluxkart.order.internal.Paying.Facts;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.PaymentExpiryChecks;
import com.polluxkart.payment.api.MoneyOfOrder;
import com.polluxkart.payment.api.NextAttempt;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.StartPayment;
import com.polluxkart.payment.api.StartedPayment;
import com.polluxkart.payment.api.VerifiedPayment;
import com.polluxkart.payment.api.VerifyPayment;
import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The job of payments that run out (#142), built by hand with a clock that the test moves, around the shop's own
 * payment. It looks at every order of the shared database, so a test first lets it take what earlier tests left due,
 * and then counts only its own orders. The ids are those of docs/design/test/issue-142-payment-expiry-job.md.
 */
final class Expiring {

  /** Written out, not taken from the job, so that a change of the stock hold fails here. */
  static final Duration HOLD = Duration.ofMinutes(30);

  static final Duration A_SECOND = Duration.ofSeconds(1);

  /** What an order whose time to pay ran out is, once every listener is done. */
  static final Facts CANCELLED =
      new Facts(
          "CANCELLED",
          "FAILED",
          1,
          "RELEASED",
          List.of("- PENDING_PAYMENT SHOPPER", "PENDING_PAYMENT CANCELLED SYSTEM"),
          0,
          0);

  final MovableClock clock = new MovableClock();
  final Asking payments;
  final PaymentExpiry job;
  final Paying paying;
  final PaymentExpiryChecks checks;
  private final JdbcTemplate database;

  Expiring(ApplicationContext shop, People people, int port) {
    this.database = shop.getBean(JdbcTemplate.class);
    this.paying = new Paying(shop, people, port);
    this.payments = new Asking(shop.getBean(PaymentApi.class));
    this.checks = shop.getBean(PaymentExpiryChecks.class);
    this.job =
        new PaymentExpiry(
            checks,
            payments,
            shop.getBean(PaidOrders.class),
            shop.getBean(OrderBook.class),
            shop.getBean(OrderStates.class),
            shop,
            shop.getBean(PlatformTransactionManager.class),
            clock);
  }

  /** Takes what earlier tests left due, so that the test meets only its own orders. */
  void takeWhatOthersLeft() {
    runAt(Instant.now().plus(HOLD).plus(A_SECOND));
    paying.awaitListeners();
    payments.asked.clear();
  }

  /** One run, as the schedule starts it at this moment. */
  int runAt(Instant when) {
    clock.advance(Duration.between(clock.instant(), when));
    return job.run();
  }

  /** One run, this long after the order was placed. */
  int runAfter(Placed order, Duration sincePlacing) {
    return runAt(placedAt(order).plus(sincePlacing));
  }

  /** One run a little after the order's stock hold ended. */
  int runAfterTheHold(Placed order) {
    return runAfter(order, HOLD.plus(A_SECOND));
  }

  /** The run that the schedule starts a minute after the last one. */
  int runAMinuteLater() {
    return runAt(clock.instant().plus(Duration.ofMinutes(1)));
  }

  Instant placedAt(Placed order) {
    return database
        .queryForObject("SELECT placed_at FROM orders.orders WHERE id = ?", Timestamp.class, order.id().value())
        .toInstant();
  }

  /** How often payment was asked what became of the money of this order. */
  int askedAbout(Placed order) {
    return (int) payments.asked.stream().filter(order.id()::equals).count();
  }

  int releasesOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM inventory.stock_movements WHERE order_id = ? AND reason = 'RELEASE'",
        Integer.class,
        order.id().value());
  }

  int ranOutEmailsOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM notification.email_outbox WHERE dedupe_key = ?",
        Integer.class,
        "order.payment_ran_out/" + order.id().value());
  }

  /** The note of the move that cancelled the order, for the history that admins read. */
  String noteOfTheCancel(Placed order) {
    return database.queryForObject(
        "SELECT note FROM orders.order_status_history WHERE order_id = ? AND to_status = 'CANCELLED'",
        String.class,
        order.id().value());
  }

  /** How many rows the job keeps for the order: none until it was due at a run. */
  int checksOf(Placed order) {
    return database.queryForObject(
        "SELECT count(*) FROM orders.payment_expiry_checks WHERE order_id = ?", Integer.class, order.id().value());
  }

  Instant nextCheckOf(Placed order) {
    return database
        .queryForObject(
            "SELECT next_check_at FROM orders.payment_expiry_checks WHERE order_id = ?",
            Timestamp.class,
            order.id().value())
        .toInstant();
  }

  /** Saved for each listener in the transaction of the cancel, whether the listener is done or not. */
  int ranOutEventsOf(Placed order, String listener) {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = ? AND serialized_event LIKE ?",
        Integer.class,
        listener,
        "%" + order.id().value() + "%");
  }

  ReservationId reservationOf(Placed order) {
    return new ReservationId(
        database.queryForObject(
            "SELECT reservation_id FROM orders.orders WHERE id = ?", UUID.class, order.id().value()));
  }

  /**
   * The shop's payment, which remembers whom the job asked about, and may do something around an answer: a capture
   * that comes just after it, or a failure.
   */
  static final class Asking implements PaymentApi {

    final Queue<OrderId> asked = new ConcurrentLinkedQueue<>();
    private final PaymentApi real;
    private volatile BiFunction<OrderId, Function<OrderId, MoneyOfOrder>, MoneyOfOrder> around =
        (order, real) -> real.apply(order);

    Asking(PaymentApi real) {
      this.real = real;
    }

    /** From now on, each answer comes through this. */
    void around(BiFunction<OrderId, Function<OrderId, MoneyOfOrder>, MoneyOfOrder> what) {
      around = what;
    }

    @Override
    public MoneyOfOrder moneyOf(OrderId order) {
      asked.add(order);
      return around.apply(order, real::moneyOf);
    }

    @Override
    public StartedPayment start(StartPayment command) {
      return real.start(command);
    }

    @Override
    public NextAttempt nextAttempt(OrderId order) {
      return real.nextAttempt(order);
    }

    @Override
    public VerifiedPayment verify(VerifyPayment command) {
      return real.verify(command);
    }

    @Override
    public List<PaymentCaptured> taken(OrderId order) {
      return real.taken(order);
    }

    @Override
    public RefundAnswer refund(RefundPayment command) {
      return real.refund(command);
    }
  }
}
