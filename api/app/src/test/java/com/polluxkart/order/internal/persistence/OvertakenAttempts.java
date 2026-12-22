package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.Attempt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The real attempts, where a test can make something happen right before a run stops: such as another run of the same
 * attempt that saves its order first, so that the stop comes second.
 */
public class OvertakenAttempts extends Attempts {

  /** Runs once, before the next stop, outside the row's lock: the stop has not touched the row yet. */
  public static final AtomicReference<Runnable> BEFORE_A_STOP = new AtomicReference<>();

  public OvertakenAttempts(JdbcClient database) {
    super(database);
  }

  @Override
  public boolean end(UUID user, UUID key, UUID orderId, Attempt.State as) {
    Runnable before = as == Attempt.State.STOPPED ? BEFORE_A_STOP.getAndSet(null) : null;
    if (before != null) {
      before.run();
    }
    return super.end(user, key, orderId, as);
  }
}
