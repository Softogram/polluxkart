package com.polluxkart;

/**
 * Tells the work of listeners from that of a request, a job or a test. A listener of an event runs on a thread of its
 * own, whenever it comes to that. On a slow machine an earlier test's listener is still at work while the next one
 * counts or reads what its own work caused.
 */
final class ListenerThreads {

  private ListenerThreads() {}

  /** Spring gives this name to every thread on which a listener runs. */
  static boolean isOne(String threadName) {
    return threadName.startsWith("task-");
  }
}
