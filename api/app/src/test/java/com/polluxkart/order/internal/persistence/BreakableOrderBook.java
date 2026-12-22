package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.NewOrder;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * The order's real book, whose save a test can make fail after it wrote every row and before the transaction ends, as
 * a database that goes away at that moment does.
 */
public class BreakableOrderBook extends OrderBook {

  public static final AtomicBoolean SAVE_FAILS = new AtomicBoolean();

  public BreakableOrderBook(JdbcClient database, JsonMapper json) {
    super(database, json);
  }

  @Override
  public void save(NewOrder order, String number) {
    super.save(order, number);
    if (SAVE_FAILS.get()) {
      throw new DataAccessResourceFailureException("the database of orders went away before the commit");
    }
  }
}
