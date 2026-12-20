package com.polluxkart;

import com.polluxkart.shared.Job;
import java.time.Duration;
import java.util.function.IntSupplier;

record TestJob(String name, Duration every, IntSupplier work) implements Job {

  TestJob(String name, IntSupplier work) {
    this(name, Duration.ofMinutes(1), work);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    return work.getAsInt();
  }
}
