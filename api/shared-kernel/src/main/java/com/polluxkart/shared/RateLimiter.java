package com.polluxkart.shared;

/** Refuses someone who does the same thing too often. */
public interface RateLimiter {

  /**
   * Counts one attempt. Over the limit it throws a {@link ServiceException}, which the caller does not
   * catch: the client is told how long to wait.
   *
   * @param who whose attempts are counted together, such as an email or a user id. It is never logged
   */
  void count(Limit limit, String who);

  /**
   * The same for something that the shop does by itself, and leaves out when it was often enough. Returns
   * whether to go ahead.
   */
  boolean allows(Limit limit, String who);

  /**
   * Counts one attempt of the internet connection that sent the current request. It works only while a
   * request is being answered.
   */
  void countConnection(Limit limit);
}
