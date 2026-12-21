package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.internal.LowStockLimit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The one limit of the shop, kept in a table of one row. */
@Repository
public class LowStockLimits {

  private final JdbcClient database;

  LowStockLimits(JdbcClient database) {
    this.database = database;
  }

  public LowStockLimit read() {
    return database
        .sql("SELECT units, version FROM inventory.low_stock_limit")
        .query(LowStockLimit.class)
        .single();
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public LowStockLimit hold() {
    return database
        .sql("SELECT units, version FROM inventory.low_stock_limit FOR UPDATE")
        .query(LowStockLimit.class)
        .single();
  }

  public void change(int units) {
    database
        .sql("UPDATE inventory.low_stock_limit SET units = :units, version = version + 1")
        .param("units", units)
        .update();
  }
}
