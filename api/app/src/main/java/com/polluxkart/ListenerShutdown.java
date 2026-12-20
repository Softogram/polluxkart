package com.polluxkart;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.task.TaskDecorator;
import org.springframework.stereotype.Component;

/**
 * On a stop, waits for the listeners that have work while they still have a database. By itself, Spring
 * closes the database first, which undoes what they did. It also forgets a listener whose thread has not
 * started yet, so a command that stops right after its change would leave the rest to the open shop.
 */
@Component
class ListenerShutdown implements SmartLifecycle, TaskDecorator {

  private final Duration atMost;
  private volatile boolean running;
  private int unfinished;

  ListenerShutdown(
      @Value("${spring.task.execution.shutdown.await-termination-period}") Duration atMost) {
    this.atMost = atMost;
  }

  /** Spring calls this before it starts a thread. */
  @Override
  public Runnable decorate(Runnable listener) {
    count(1);
    return () -> {
      try {
        listener.run();
      } finally {
        count(-1);
      }
    };
  }

  private synchronized void count(int change) {
    unfinished += change;
    notifyAll();
  }

  @Override
  public void start() {
    running = true;
  }

  /** Whoever needs longer is tried again after the next start. */
  @Override
  public synchronized void stop() {
    long end = System.nanoTime() + atMost.toNanos();
    try {
      for (long left = atMost.toNanos(); unfinished > 0 && left > 0; left = end - System.nanoTime()) {
        TimeUnit.NANOSECONDS.timedWait(this, left);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    running = false;
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  /** After the web server, whose last requests may still publish something. Higher numbers stop first. */
  @Override
  public int getPhase() {
    return 0;
  }
}
