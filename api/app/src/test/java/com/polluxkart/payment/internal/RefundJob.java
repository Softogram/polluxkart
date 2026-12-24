package com.polluxkart.payment.internal;

import com.polluxkart.MovableClock;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.internal.persistence.RefundBook;
import com.polluxkart.shared.Job;
import com.polluxkart.shared.Money;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The job of refunds (#145), built by hand with a clock that the test moves, around the shop's own adapter of Razorpay,
 * which counts what the job asks. It looks at every refund of the shared database, so a test first lets it take what
 * earlier tests left due, and then counts only its own refunds. The ids are those of
 * docs/design/test/issue-145-refunds.md.
 */
public final class RefundJob {

  /** Written out, not taken from the shop, so that a change of them fails here. */
  public static final Duration LEASE = Duration.ofMinutes(5);

  public static final Duration A_SECOND = Duration.ofSeconds(1);

  public final MovableClock clock = new MovableClock();
  private final Counting gateway;
  private final RefundReconciliation job;
  private final RefundBook book;
  private final JdbcTemplate database;
  private final TransactionTemplate transaction;

  public RefundJob(ApplicationContext shop) {
    this.database = shop.getBean(JdbcTemplate.class);
    this.book = shop.getBean(RefundBook.class);
    this.gateway = new Counting(shop.getBean(PaymentGateway.class));
    PlatformTransactionManager transactions = shop.getBean(PlatformTransactionManager.class);
    this.transaction = new TransactionTemplate(transactions);
    this.job =
        new RefundReconciliation(
            book,
            // The shop's own context publishes its events.
            new RazorpayRefunds(book, gateway, shop, transactions, clock),
            clock);
  }

  /** The job, to run it as the schedule does. */
  public Job job() {
    return job;
  }

  /** Takes what earlier tests left due, so that the test meets only its own refunds. */
  public void takeWhatOthersLeft() {
    runAt(Instant.now().plus(LEASE).plus(A_SECOND));
    gateway.clear();
  }

  /** One run, as the schedule starts it at this moment. */
  public int runAt(Instant when) {
    clock.advance(Duration.between(clock.instant(), when));
    return job.run();
  }

  /** How often the job asked Razorpay to make a refund of this payment of Razorpay's. */
  public int refundsAskedOf(String razorpayPayment) {
    return count(gateway.refunded, razorpayPayment);
  }

  /** How often the job asked Razorpay for the refunds of this payment of Razorpay's. */
  public int listsAskedOf(String razorpayPayment) {
    return count(gateway.listed, razorpayPayment);
  }

  /** How often the job asked Razorpay about this refund of Razorpay's. */
  public int looksAt(String razorpayRefund) {
    return count(gateway.fetched, razorpayRefund);
  }

  /** From now on, every question about this payment of Razorpay's breaks off, as a bug would. */
  public void breakOn(String razorpayPayment) {
    gateway.broken.add(razorpayPayment);
  }

  public void mendAll() {
    gateway.broken.clear();
    gateway.misnamed.clear();
  }

  /** From now on, Razorpay's answer about this refund of Razorpay's names another payment, as a mistake would. */
  public void misnameThePaymentOf(String razorpayRefund) {
    gateway.misnamed.add(razorpayRefund);
  }

  /**
   * Writes a refund as the request does before it asks Razorpay, and nothing else: as when the program stopped between
   * the two, or another server holds it. Due at this moment.
   */
  public UUID writtenOnly(UUID attempt, UUID order, Money amount, Instant due) {
    return transaction.execute(
        status -> {
          var captured =
              book.holdCaptured(attempt, order).orElseThrow(() -> new AssertionError("not a captured attempt"));
          Instant now = Instant.now();
          return book.add(captured, UUID.randomUUID(), amount, RefundReason.CANCELLED, now, due)
              .id();
        });
  }

  /** The refund as it is kept: its status, and its next look, null once it ended. */
  public record Kept(String status, @Nullable String razorpayRefundId, @Nullable Instant next) {}

  public Kept keptOf(UUID refund) {
    return database.queryForObject(
        """
        SELECT status, razorpay_refund_id,
               CASE WHEN next_check_at = 'infinity' THEN NULL ELSE next_check_at END AS next
          FROM payment.refunds WHERE id = ?
        """,
        (row, number) -> {
          Timestamp next = row.getTimestamp("next");
          return new Kept(
              row.getString("status"), row.getString("razorpay_refund_id"), next == null ? null : next.toInstant());
        },
        refund);
  }

  private static int count(Queue<String> asked, String id) {
    return (int) asked.stream().filter(id::equals).count();
  }

  /** The shop's adapter, which remembers what the job asked about, and breaks a look on purpose. */
  private static final class Counting implements PaymentGateway {

    final Queue<String> refunded = new ConcurrentLinkedQueue<>();
    final Queue<String> listed = new ConcurrentLinkedQueue<>();
    final Queue<String> fetched = new ConcurrentLinkedQueue<>();
    final Set<String> broken = ConcurrentHashMap.newKeySet();
    final Set<String> misnamed = ConcurrentHashMap.newKeySet();
    private final PaymentGateway real;

    Counting(PaymentGateway real) {
      this.real = real;
    }

    void clear() {
      refunded.clear();
      listed.clear();
      fetched.clear();
    }

    @Override
    public ProviderRefund refund(String razorpayPaymentId, Money amount, UUID refund) {
      refunded.add(razorpayPaymentId);
      breakIfAsked(razorpayPaymentId);
      return real.refund(razorpayPaymentId, amount, refund);
    }

    @Override
    public List<ProviderRefund> refundsOf(String razorpayPaymentId) {
      listed.add(razorpayPaymentId);
      breakIfAsked(razorpayPaymentId);
      return real.refundsOf(razorpayPaymentId);
    }

    @Override
    public ProviderRefund fetchRefund(String razorpayRefundId) {
      fetched.add(razorpayRefundId);
      ProviderRefund found = real.fetchRefund(razorpayRefundId);
      breakIfAsked(found.razorpayPaymentId());
      if (misnamed.contains(razorpayRefundId)) {
        return new ProviderRefund(
            found.id(), "pay_AnotherPayment01", found.paise(), found.currency(), found.state(), found.receipt());
      }
      return found;
    }

    private void breakIfAsked(String razorpayPaymentId) {
      if (broken.contains(razorpayPaymentId)) {
        throw new IllegalStateException("a look that breaks off, as a bug would");
      }
    }

    @Override
    public List<ProviderPayment> paymentsOf(String razorpayOrderId) {
      throw new AssertionError("refund_reconciliation never asks about payments");
    }

    @Override
    public String keyId() {
      return real.keyId();
    }

    @Override
    public ProviderOrder createOrder(Money amount, UUID receipt, String orderNumber) {
      throw new AssertionError("refund_reconciliation never creates an order");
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
      throw new AssertionError("refund_reconciliation never asks about payments");
    }
  }
}
