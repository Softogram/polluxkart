package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.Consignment;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What a parcel of an order is worth, and the limit of e-way bills (#431), with one query, from the same function and
 * the same row that the database's own rules read, so that both doors count alike.
 */
@Repository
public class Consignments {

  private final JdbcClient database;

  Consignments(JdbcClient database) {
    this.database = database;
  }

  /** The parcel of the sale: the order's total. */
  public Consignment ofSale(OrderId order) {
    return of(order, false);
  }

  /** The parcel of the replacement: its goods with their GST. */
  public Consignment ofReplacement(OrderId order) {
    return of(order, true);
  }

  private Consignment of(OrderId order, boolean replacement) {
    return database
        .sql(
            """
            SELECT orders.consignment_value(:order, :replacement) AS value_paise, from_paise
              FROM orders.eway_bill_rule
            """)
        .param("order", order.value())
        .param("replacement", replacement)
        .query(
            (row, number) ->
                new Consignment(new Money(row.getLong("value_paise")), new Money(row.getLong("from_paise"))))
        .single();
  }
}
