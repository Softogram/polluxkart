package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.NewOrder;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * The order's real book, whose save a test can make fail after it wrote every row and before the transaction ends, as
 * a database that goes away at that moment does, or make the database refuse with a number that is taken.
 */
public class BreakableOrderBook extends OrderBook {

  public static final AtomicBoolean SAVE_FAILS = new AtomicBoolean();

  /** A number that every save takes while it is set, such as one that an order has already (#134). */
  public static final AtomicReference<String> NUMBER = new AtomicReference<>();

  public BreakableOrderBook(JdbcClient database, JsonMapper json) {
    super(database, json);
  }

  @Override
  public boolean save(NewOrder order, String number) {
    String taken = NUMBER.get();
    boolean saved = super.save(order, taken == null ? number : taken);
    if (SAVE_FAILS.get()) {
      throw new DataAccessResourceFailureException("the database of orders went away before the commit");
    }
    return saved;
  }
}
