package com.polluxkart.order.api;

import com.polluxkart.shared.UserId;
import java.util.List;

/**
 * What the orders say when a shopper wants to delete their account (#167). Somebody whose parcel or money is on its
 * way must stay reachable.
 */
public interface LeavingShoppersApi {

  /** The orders that stand in the way, the newest first. Changes nothing. */
  List<UnfinishedOrder> unfinishedOf(UserId shopper);

  /**
   * Promises that no order of this shopper begins in the next ten minutes, and that none comes back to life, so the
   * account can be deleted now. The promise ends by itself, and a second one only makes it longer.
   *
   * @throws com.polluxkart.shared.ServiceException {@code orders_not_finished} when an order stands in the way, and
   *     then nothing is promised
   */
  void letGo(UserId shopper);
}
