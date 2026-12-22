package com.polluxkart.identity.api;

import com.polluxkart.shared.UserId;
import java.util.UUID;

/**
 * A shopper's copy of their own data (#166). Each service gives its own part, and the program puts them into
 * one file. Identity keeps the record of each request, the limit, and the email that tells the shopper.
 */
public interface DataExportApi {

  /** Copies a day for one account, a day in India. */
  int MOST_A_DAY = 5;

  /**
   * Writes down that the shopper asked, while nobody else of theirs is asking.
   *
   * @return the id of the request, to answer it with
   * @throws com.polluxkart.shared.ServiceException {@code too_many_exports} for one more than {@link
   *     #MOST_A_DAY} on one day in India. Then nothing is written down
   */
  UUID begin(UserId user);

  /**
   * The account's own part, as it is at one moment.
   *
   * @param answering the request that this part is for, which is not among the earlier ones
   */
  AccountData accountOf(UserId user, UUID answering);

  /** The file was made: the record says so, the history of the account too, and the shopper gets an email. */
  void finish(UserId user, UUID request);

  /** A part could not be read, and the shopper got no file. Such a request does not count. */
  void fail(UserId user, UUID request);
}
