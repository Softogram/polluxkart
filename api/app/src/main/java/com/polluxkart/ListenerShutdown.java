package com.polluxkart;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * On a stop, waits for the listeners that are running while they still have a database. By itself, Spring
 * closes the database first, which undoes what they did.
 */
@Component
class ListenerShutdown implements SmartLifecycle {

  private final SimpleAsyncTaskExecutor listeners;
  private volatile boolean running;

  ListenerShutdown(
      @Qualifier(TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME)
          SimpleAsyncTaskExecutor listeners) {
    this.listeners = listeners;
  }

  @Override
  public void start() {
    running = true;
  }

  /** Waits as long as spring.task.execution.shutdown allows. */
  @Override
  public void stop() {
    listeners.close();
    running = false;
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  /** What is closed cannot open again, and during a pause nobody takes the database away. */
  @Override
  public boolean isPauseable() {
    return false;
  }

  /** After the web server, whose last requests may still publish something. Higher numbers stop first. */
  @Override
  public int getPhase() {
    return 0;
  }
}
