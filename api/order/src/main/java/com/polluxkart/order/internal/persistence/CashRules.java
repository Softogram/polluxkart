package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.CashRule;
import com.polluxkart.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The one rule of cash on delivery, kept in a table of one row, and the open cash orders of a shopper. */
@Repository
public class CashRules {

  private static final String READ = "SELECT most_total_paise, open_orders_most, fee_paise, version FROM orders.cash_rule";

  private final JdbcClient database;

  CashRules(JdbcClient database) {
    this.database = database;
  }

  public CashRule.Saved read() {
    return database.sql(READ).query(CashRules::saved).single();
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public CashRule.Saved hold() {
    return database.sql(READ + " FOR UPDATE").query(CashRules::saved).single();
  }

  /**
   * What the quote needs: the rule, and how many orders paid in cash the shopper has on their way, counted as the
   * database counts them when it saves an order. One query.
   */
  public ForShopper forShopper(UUID user) {
    return database
        .sql(
            """
            SELECT most_total_paise, open_orders_most, fee_paise, version, orders.open_cash_orders(:user) AS open_orders
              FROM orders.cash_rule
            """)
        .param("user", user)
        .query((row, number) -> new ForShopper(saved(row, number).rule(), row.getInt("open_orders")))
        .single();
  }

  /**
   * @param openOrders orders paid in cash that are confirmed, packed or shipped
   */
  public record ForShopper(CashRule rule, int openOrders) {}

  public void change(CashRule rule) {
    database
        .sql(
            """
            UPDATE orders.cash_rule
               SET most_total_paise = :most, open_orders_most = :open, fee_paise = :fee, version = version + 1
            """)
        .param("most", rule.mostTotal().paise())
        .param("open", rule.openOrdersMost())
        .param("fee", rule.fee().paise())
        .update();
  }

  private static CashRule.Saved saved(ResultSet row, int number) throws SQLException {
    return new CashRule.Saved(
        new CashRule(
            new Money(row.getLong("most_total_paise")),
            row.getInt("open_orders_most"),
            new Money(row.getLong("fee_paise"))),
        row.getLong("version"));
  }
}
