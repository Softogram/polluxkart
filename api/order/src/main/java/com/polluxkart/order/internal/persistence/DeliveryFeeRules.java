package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.DeliveryFeeRule;
import com.polluxkart.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The one rule of the delivery fee, kept in a table of one row. */
@Repository
public class DeliveryFeeRules {

  private static final String READ = "SELECT fee_paise, free_from_paise, version FROM orders.delivery_fee_rule";

  private final JdbcClient database;

  DeliveryFeeRules(JdbcClient database) {
    this.database = database;
  }

  /** The fee and the value from which delivery is free come from one row in one query, so always from one version. */
  public DeliveryFeeRule.Saved read() {
    return database.sql(READ).query(DeliveryFeeRules::saved).single();
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public DeliveryFeeRule.Saved hold() {
    return database.sql(READ + " FOR UPDATE").query(DeliveryFeeRules::saved).single();
  }

  public void change(DeliveryFeeRule rule) {
    database
        .sql(
            """
            UPDATE orders.delivery_fee_rule
               SET fee_paise = :fee, free_from_paise = :freeFrom, version = version + 1
            """)
        .param("fee", rule.fee().paise())
        .param("freeFrom", paiseOf(rule.freeFrom()))
        .update();
  }

  private static DeliveryFeeRule.Saved saved(ResultSet row, int number) throws SQLException {
    long freeFrom = row.getLong("free_from_paise");
    Money from = row.wasNull() ? null : new Money(freeFrom);
    return new DeliveryFeeRule.Saved(
        new DeliveryFeeRule(new Money(row.getLong("fee_paise")), from), row.getLong("version"));
  }

  private static @Nullable Long paiseOf(@Nullable Money money) {
    return money == null ? null : money.paise();
  }
}
