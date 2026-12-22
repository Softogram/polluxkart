package com.polluxkart.notification.internal;

import com.polluxkart.notification.api.Suppression;
import com.polluxkart.notification.api.SuppressionReason;
import com.polluxkart.notification.api.SuppressionsApi;
import com.polluxkart.shared.EmailAddress;
import java.sql.Timestamp;
import java.time.Clock;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The table of addresses that get no email. Capital letters make no difference. */
@Component
class Suppressions implements SuppressionsApi {

  private final JdbcClient database;
  private final Clock clock;

  Suppressions(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  /** A second time changes nothing, because the same report may come twice. */
  void add(EmailAddress address, SuppressionReason reason) {
    database
        .sql(
            """
            INSERT INTO notification.email_suppressions (email, reason, created_at)
            VALUES (cast(:email AS citext), :reason, :now)
            ON CONFLICT (email) DO NOTHING
            """)
        .param("email", address.value())
        .param("reason", reason.name())
        .param("now", Timestamp.from(clock.instant()))
        .update();
  }

  boolean contains(EmailAddress address) {
    return database
        .sql(
            """
            SELECT EXISTS (SELECT FROM notification.email_suppressions
                            WHERE email = cast(:email AS citext))
            """)
        .param("email", address.value())
        .query(Boolean.class)
        .single();
  }

  @Override
  public @Nullable Suppression of(EmailAddress address) {
    return database
        .sql(
            """
            SELECT reason, created_at FROM notification.email_suppressions
             WHERE email = cast(:email AS citext)
            """)
        .param("email", address.value())
        .query(
            (row, number) ->
                new Suppression(
                    SuppressionReason.valueOf(row.getString("reason")),
                    row.getTimestamp("created_at").toInstant()))
        .optional()
        .orElse(null);
  }

  @Override
  public boolean lift(EmailAddress address) {
    return database
            .sql("DELETE FROM notification.email_suppressions WHERE email = cast(:email AS citext)")
            .param("email", address.value())
            .update()
        == 1;
  }
}
