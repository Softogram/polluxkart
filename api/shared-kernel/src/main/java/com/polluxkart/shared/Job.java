package com.polluxkart.shared;

import java.time.Duration;

/**
 * Something the program does again and again by itself, such as giving back stock that nobody paid for. A
 * service provides one as a bean, and the program does the rest: it starts each run, makes sure that only
 * one server does it, and writes down how it went.
 *
 * <p>A run can be cut off at any point, and a second one can begin after {@link #atMost()}. So every run
 * looks for what is still to do, and doing a thing twice must do no harm.
 */
public interface Job {

  /** In the form {@code reservation_expiry}. Alarms look for it, so it never changes. */
  String name();

  Duration every();

  /** After this long a run counts as dead, and the next one may begin. Much longer than any real run. */
  Duration atMost();

  /** Does what is there to do, and says how many things that were. After a failure the next run tries again. */
  int run();
}
