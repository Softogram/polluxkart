package com.polluxkart.payment.internal;

import com.polluxkart.MovableClock;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.persistence.AttemptChecks;
import com.polluxkart.payment.internal.persistence.PaymentAttempts;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.Money;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The job of payments that hang (#143), built by hand with a clock that the test moves, around the shop's own adapter
 * of Razorpay. It looks at every attempt of the shared database, so a test first lets it take what earlier tests left
 * due, and then counts only its own attempts. The ids are those of
 * docs/design/test/issue-143-payment-reconciliation.md.
 */
public final class Reconciling {

  /** Written out, not taken from the job, so that a change of it fails here. */
  public static final Duration WATCH_FROM = Duration.ofHours(1);

  public static final Duration LEASE = Duration.ofMinutes(5);

  public static final Duration A_SECOND = Duration.ofSeconds(1);

  /** Where an attempt's watch stands. */
  public record Check(@Nullable Instant next, @Nullable Instant stuckSince, @Nullable Instant givenUpAt) {

    /** Its watch has ended. */
    public boolean ended() {
      return next == null;
    }
  }

  public final MovableClock clock = new MovableClock();
  private final Counting gateway;
  private final PaymentReconciliation job;
  private final AttemptChecks checks;
  private final JdbcTemplate database;

  public Reconciling(ApplicationContext shop) {
    this.database = shop.getBean(JdbcTemplate.class);
    this.gateway = new Counting(shop.getBean(PaymentGateway.class));
    this.checks = shop.getBean(AttemptChecks.class);
    PaymentAttempts attempts = shop.getBean(PaymentAttempts.class);
    this.job =
        new PaymentReconciliation(
            checks,
            attempts,
            new RazorpayMoney(
                attempts, gateway, shop.getBean(Captures.class), shop.getBean(PlatformTransactionManager.class)),
            clock);
  }

  /** The job, to run it as the schedule does. */
  public Job job() {
    return job;
  }

  /** Takes what earlier tests left due, so that the test meets only its own attempts. */
  public void takeWhatOthersLeft() {
    runAt(Instant.now().plus(WATCH_FROM).plus(A_SECOND));
    gateway.asked.clear();
  }

  /** One run, as the schedule starts it at this moment. */
  public int runAt(Instant when) {
    clock.advance(Duration.between(clock.instant(), when));
    return job.run();
  }

  /** How often the job asked Razorpay for the payments of this order of Razorpay's. */
  public int askedAbout(String razorpayOrder) {
    return (int) gateway.asked.stream().filter(razorpayOrder::equals).count();
  }

  /** From now on, a question about this order of Razorpay's breaks off, as a bug would. */
  public void breakOn(String razorpayOrder) {
    gateway.broken.add(razorpayOrder);
  }

  public void mendAll() {
    gateway.broken.clear();
  }

  /** When the attempt with this order of Razorpay's began. */
  public Instant startOf(String razorpayOrder) {
    return database
        .queryForObject(
            "SELECT started_at FROM payment.payments WHERE razorpay_order_id = ?", Timestamp.class, razorpayOrder)
        .toInstant();
  }

  public UUID attemptOf(String razorpayOrder) {
    return database.queryForObject(
        "SELECT id FROM payment.payments WHERE razorpay_order_id = ?", UUID.class, razorpayOrder);
  }

  /** The row of the job for this attempt, or nothing when it has none. */
  public Optional<Check> checkOf(String razorpayOrder) {
    return database
        .query(
            """
            SELECT CASE WHEN c.next_check_at = 'infinity' THEN NULL ELSE c.next_check_at END AS next,
                   c.stuck_since, c.given_up_at
              FROM payment.attempt_checks c JOIN payment.payments p ON p.id = c.attempt_id
             WHERE p.razorpay_order_id = ?
            """,
            (row, number) ->
                new Check(momentIn(row, "next"), momentIn(row, "stuck_since"), momentIn(row, "given_up_at")),
            razorpayOrder)
        .stream()
        .findFirst();
  }

  /** How many rows the job keeps for the attempts of this order. */
  public int checksOfOrder(UUID order) {
    return database.queryForObject(
        """
        SELECT count(*) FROM payment.attempt_checks c JOIN payment.payments p ON p.id = c.attempt_id
         WHERE p.order_id = ?
        """,
        Integer.class,
        order);
  }

  /** Gives every watched attempt that began before this moment its row, as a run does first. */
  public void addDue(Instant startedBefore) {
    checks.addDue(startedBefore);
  }

  /** Takes an attempt as a run on another server does, which then dies on its way. */
  public Optional<UUID> claim(Instant runStarted) {
    return checks.claim(runStarted, runStarted.plus(LEASE));
  }

  /** Gives the attempt up, as a look does that heard money on its way after the end of its watch. */
  public boolean giveUp(UUID attempt, Instant at) {
    return checks.giveUp(attempt, at);
  }

  public int stuckCount() {
    return checks.stuckCount();
  }

  public Set<UUID> givenUp(List<UUID> attempts) {
    return checks.givenUp(attempts);
  }

  /** When the stand-in created this payment, as Razorpay says it, to the second. */
  public static Instant createdAtOf(String payment) {
    return Instant.ofEpochSecond(
        RazorpayStandIn.api("GET", "/v1/payments/" + payment, null).json().required("created_at").asLong());
  }

  private static @Nullable Instant momentIn(java.sql.ResultSet row, String column) throws java.sql.SQLException {
    Timestamp moment = row.getTimestamp(column);
    return moment == null ? null : moment.toInstant();
  }

  /** The shop's adapter, which remembers what the job asked about, and breaks a look on purpose. */
  private static final class Counting implements PaymentGateway {

    final Queue<String> asked = new ConcurrentLinkedQueue<>();
    final Set<String> broken = ConcurrentHashMap.newKeySet();
    private final PaymentGateway real;

    Counting(PaymentGateway real) {
      this.real = real;
    }

    @Override
    public List<ProviderPayment> paymentsOf(String razorpayOrderId) {
      asked.add(razorpayOrderId);
      if (broken.contains(razorpayOrderId)) {
        throw new IllegalStateException("a look that breaks off, as a bug would");
      }
      return real.paymentsOf(razorpayOrderId);
    }

    @Override
    public String keyId() {
      return real.keyId();
    }

    @Override
    public ProviderOrder createOrder(Money amount, UUID receipt, String orderNumber) {
      return real.createOrder(amount, receipt, orderNumber);
    }

    @Override
    public boolean genuine(String razorpayOrderId, String razorpayPaymentId, String signature) {
      return real.genuine(razorpayOrderId, razorpayPaymentId, signature);
    }

    @Override
    public boolean signedByRazorpay(byte[] body, String signature) {
      return real.signedByRazorpay(body, signature);
    }

    @Override
    public ProviderEvent readEvent(byte[] body, @Nullable String eventId) {
      return real.readEvent(body, eventId);
    }

    @Override
    public ProviderPayment fetchPayment(String razorpayPaymentId) {
      return real.fetchPayment(razorpayPaymentId);
    }

    @Override
    public ProviderRefund refund(String razorpayPaymentId, Money amount, UUID refund) {
      throw new AssertionError("payment_reconciliation never refunds");
    }

    @Override
    public List<ProviderRefund> refundsOf(String razorpayPaymentId) {
      throw new AssertionError("payment_reconciliation never asks about refunds");
    }

    @Override
    public ProviderRefund fetchRefund(String razorpayRefundId) {
      throw new AssertionError("payment_reconciliation never asks about refunds");
    }
  }
}
