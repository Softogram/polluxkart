package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.Attempt;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The attempts of shoppers to place an order, one row for each shopper and idempotency key. The two steps that end a
 * run, the save and the stop, each change the row only while it is that run's and still {@code PLACING}, under the
 * row's lock, so exactly one of them wins.
 */
@Repository
public class Attempts {

  private static final String COLUMNS = "fingerprint, state, order_id, reservation_key, started_at";

  private final JdbcClient database;

  Attempts(JdbcClient database) {
    this.database = database;
  }

  public Optional<Attempt> find(UUID user, UUID key) {
    return database
        .sql("SELECT " + COLUMNS + " FROM orders.attempts WHERE user_id = :user AND idempotency_key = :key")
        .param("user", user)
        .param("key", key)
        .query(Attempts::attempt)
        .optional();
  }

  /** And holds it until the transaction ends, so that another request of the same attempt waits. */
  public Optional<Attempt> hold(UUID user, UUID key) {
    return database
        .sql(
            "SELECT " + COLUMNS
                + " FROM orders.attempts WHERE user_id = :user AND idempotency_key = :key FOR UPDATE")
        .param("user", user)
        .param("key", key)
        .query(Attempts::attempt)
        .optional();
  }

  /**
   * A new attempt with a run of its own, with a new order id and a new key for its reservation. Nothing when the key
   * came before: two requests at the same moment meet at the primary key, and the second gets nothing.
   */
  public Optional<Attempt> claim(UUID user, UUID key, String fingerprint, Instant now) {
    return database
        .sql(
            """
            INSERT INTO orders.attempts (user_id, idempotency_key, fingerprint, state, started_at)
            VALUES (:user, :key, :fingerprint, 'PLACING', :now)
            ON CONFLICT (user_id, idempotency_key) DO NOTHING
            RETURNING """
                + " " + COLUMNS)
        .param("user", user)
        .param("key", key)
        .param("fingerprint", fingerprint)
        .param("now", Timestamp.from(now))
        .query(Attempts::attempt)
        .optional();
  }

  /** A new run of a stopped attempt, with a new order id and a new key for its reservation. Hold the row first. */
  public Attempt startAgain(UUID user, UUID key, Instant now) {
    return database
        .sql(
            """
            UPDATE orders.attempts
               SET state = 'PLACING', order_id = uuidv7(), reservation_key = gen_random_uuid(), started_at = :now
             WHERE user_id = :user AND idempotency_key = :key AND state = 'STOPPED'
            RETURNING """
                + " " + COLUMNS)
        .param("user", user)
        .param("key", key)
        .param("now", Timestamp.from(now))
        .query(Attempts::attempt)
        .single();
  }

  /** The run of a request that died goes on in this one, with the same order and reservation. Hold the row first. */
  public void takeOver(UUID user, UUID key, Instant now) {
    int changed =
        database
            .sql(
                """
                UPDATE orders.attempts SET started_at = :now
                 WHERE user_id = :user AND idempotency_key = :key AND state = 'PLACING'
                """)
            .param("user", user)
            .param("key", key)
            .param("now", Timestamp.from(now))
            .update();
    if (changed != 1) {
      throw new IllegalStateException("a run is taken over only while it is placing, under its lock");
    }
  }

  /**
   * Ends the run of this order as {@code PLACED} or {@code STOPPED}, when it is still the attempt's run and still
   * placing. It waits for the row while another transaction holds it.
   *
   * @return whether this call ended it. False when another run of the attempt ended it first
   */
  public boolean end(UUID user, UUID key, UUID orderId, Attempt.State as) {
    if (as == Attempt.State.PLACING) {
      throw new IllegalArgumentException("a run ends as placed or stopped");
    }
    return database
            .sql(
                """
                UPDATE orders.attempts SET state = :as
                 WHERE user_id = :user AND idempotency_key = :key AND order_id = :order AND state = 'PLACING'
                """)
            .param("as", as.name())
            .param("user", user)
            .param("key", key)
            .param("order", orderId)
            .update()
        == 1;
  }

  private static Attempt attempt(ResultSet row, int number) throws SQLException {
    return new Attempt(
        row.getString("fingerprint"),
        Attempt.State.valueOf(row.getString("state")),
        row.getObject("order_id", UUID.class),
        row.getObject("reservation_key", UUID.class),
        row.getTimestamp("started_at").toInstant());
  }
}
