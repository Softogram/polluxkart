package com.polluxkart.payment.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * When the job {@code payment_reconciliation} looks at each attempt that Razorpay could still pay (#143). Each method
 * is one statement, which commits by itself: no lock outlives it, so the job asks Razorpay with nothing held.
 *
 * <p>An attempt is watched when it has a Razorpay order and is not captured: {@code CREATED}, {@code AUTHORIZED} or
 * {@code MISMATCHED}. Its row stays at infinity once its watch has ended.
 */
@Repository
public class AttemptChecks {

  private final JdbcClient database;

  AttemptChecks(JdbcClient database) {
    this.database = database;
  }

  /**
   * Gives every watched attempt that began before this moment and has no row one, to be looked at first. Two runs at
   * once write each row once.
   *
   * @return how many attempts became watched since the last run
   */
  public int addDue(Instant startedBefore) {
    return database
        .sql(
            """
            INSERT INTO payment.attempt_checks (attempt_id, next_check_at)
            SELECT p.id, '-infinity' FROM payment.payments p
             WHERE p.status IN ('CREATED', 'AUTHORIZED', 'MISMATCHED') AND p.started_at < :startedBefore
               AND NOT EXISTS (SELECT 1 FROM payment.attempt_checks c WHERE c.attempt_id = p.id)
            ON CONFLICT (attempt_id) DO NOTHING
            """)
        .param("startedBefore", Timestamp.from(startedBefore))
        .update();
  }

  /**
   * Takes the attempt that is due soonest, that nobody has taken and that no look of this run has left, until its
   * lease ends. A row that another run is taking at this moment is passed over, and one that it took meanwhile is read
   * again and left.
   *
   * @param runStarted a look of this run leaves an attempt with a later moment, so no run takes an attempt twice
   * @return nothing when no attempt is left for this run
   */
  public Optional<UUID> claim(Instant runStarted, Instant leaseEnds) {
    return database
        .sql(
            """
            UPDATE payment.attempt_checks SET next_check_at = :leaseEnds
             WHERE attempt_id = (
                   SELECT attempt_id FROM payment.attempt_checks
                    WHERE next_check_at <= :runStarted
                    ORDER BY next_check_at, attempt_id
                    LIMIT 1
                      FOR UPDATE SKIP LOCKED)
            RETURNING attempt_id
            """)
        .param("runStarted", Timestamp.from(runStarted))
        .param("leaseEnds", Timestamp.from(leaseEnds))
        .query(UUID.class)
        .optional();
  }

  /** Razorpay holds money of it that it has not taken, or did not answer: stuck since the first such look. */
  public void stuck(UUID attempt, Instant since, Instant next) {
    database
        .sql(
            """
            UPDATE payment.attempt_checks SET stuck_since = coalesce(stuck_since, :since), next_check_at = :next
             WHERE attempt_id = :attempt
            """)
        .param("attempt", attempt)
        .param("since", Timestamp.from(since))
        .param("next", Timestamp.from(next))
        .update();
  }

  /** Razorpay holds no money of it now, and may still be paid for it. */
  public void quiet(UUID attempt, Instant next) {
    database
        .sql("UPDATE payment.attempt_checks SET stuck_since = NULL, next_check_at = :next WHERE attempt_id = :attempt")
        .param("attempt", attempt)
        .param("next", Timestamp.from(next))
        .update();
  }

  /** Its money was taken, or Razorpay can no longer be paid for it: never looked at again. */
  public void done(UUID attempt) {
    database
        .sql(
            """
            UPDATE payment.attempt_checks SET stuck_since = NULL, next_check_at = 'infinity'
             WHERE attempt_id = :attempt
            """)
        .param("attempt", attempt)
        .update();
  }

  /**
   * The watch ends with money of it that Razorpay still calls authorized or at work. Only while the attempt is not
   * captured: a capture always wins.
   *
   * @return false when it was captured meanwhile
   */
  public boolean giveUp(UUID attempt, Instant at) {
    return database
            .sql(
                """
                UPDATE payment.attempt_checks
                   SET given_up_at = :at, stuck_since = NULL, next_check_at = 'infinity'
                 WHERE attempt_id = :attempt AND given_up_at IS NULL
                   AND NOT EXISTS (SELECT 1 FROM payment.payments p WHERE p.id = :attempt AND p.status = 'CAPTURED')
                """)
            .param("attempt", attempt)
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }

  /** Every stuck attempt that is not captured meanwhile, also those that the last runs did not look at. */
  public int stuckCount() {
    return database
        .sql(
            """
            SELECT count(*) FROM payment.attempt_checks c JOIN payment.payments p ON p.id = c.attempt_id
             WHERE c.stuck_since IS NOT NULL AND p.status <> 'CAPTURED'
            """)
        .query(Integer.class)
        .single();
  }

  /** Those of these attempts that the job gave up. */
  public Set<UUID> givenUp(List<UUID> attempts) {
    if (attempts.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(
        database
            .sql(
                """
                SELECT attempt_id FROM payment.attempt_checks
                 WHERE attempt_id IN (:attempts) AND given_up_at IS NOT NULL
                """)
            .param("attempts", attempts)
            .query(UUID.class)
            .list());
  }
}
