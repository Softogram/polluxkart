package com.polluxkart.inventory.api;

import com.polluxkart.shared.SkuId;
import java.util.List;

/**
 * What other services may ask inventory.
 *
 * <p>The order service holds stock for an order with {@link #reserve}, before it saves the order, and tells
 * inventory afterwards what became of it. A reservation moves one way only, so a repeated commit, release,
 * consume or send back changes nothing, and answers as the first did.
 */
public interface InventoryApi {

  /**
   * How long delivery to this pincode takes, and whether cash on delivery is offered there, from the
   * directory and the first delivery area that covers it, with one query. A pincode that the directory does
   * not have, or whose area nobody decided, is an answer too.
   */
  DeliveryEstimate deliveryEstimate(Pincode pincode);

  /** The most versions of one question about stock. */
  int MOST_VERSIONS = 100;

  /**
   * How many units of each version can be bought now, each once and in the order asked, with one query. A version
   * that was never received has 0. A cart asks before it takes a version.
   *
   * @param skus at most {@link #MOST_VERSIONS}
   */
  List<Available> available(List<SkuId> skus);

  /**
   * Holds the units of every line, or of none. Two orders can never get the same last unit. Sent again with
   * the same key, it holds nothing a second time and gives the first answer.
   *
   * @throws com.polluxkart.shared.ServiceException {@code idempotency_key_reused} for a key that came with
   *     another request, and {@code order_holds_stock} when the order holds stock already
   */
  Reservation reserve(ReserveStock command);

  /**
   * Keeps the units held for a confirmed order: cash on delivery saved, or payment captured. Allowed for an
   * active reservation, also after its hold time.
   *
   * @throws com.polluxkart.shared.ServiceException {@code reservation_not_found}
   */
  ReservationMove commit(ReservationId reservation);

  /**
   * Gives the units back, because the order failed, was cancelled, or its payment ran out. Allowed for an
   * active or a committed reservation.
   *
   * @throws com.polluxkart.shared.ServiceException {@code reservation_not_found}
   */
  ReservationMove release(ReservationId reservation);

  /**
   * The units leave the shop with their order: on hand and held fall together. Allowed for a committed
   * reservation.
   *
   * @throws com.polluxkart.shared.ServiceException {@code reservation_not_found}
   */
  ReservationMove consume(ReservationId reservation);

  /**
   * The order's parcel came back undelivered, and the units that passed the shop's check go back on sale (#152): on
   * hand grows by them, and held stays. The others were written off, and the numbers do not count them since the
   * parcel left. Allowed for a consumed reservation, and repeatable: a reservation that came back changes nothing.
   *
   * @param units one for each version of the reservation, each no more than it held
   * @throws IllegalArgumentException when {@code units} does not name each version of the reservation once, or
   *     names more units than it held, which only a mistake of the caller sends
   * @throws com.polluxkart.shared.ServiceException {@code reservation_not_found}
   */
  ReservationMove sendBack(ReservationId reservation, List<UnitsBack> units);

  /**
   * The shop accepted the return of the delivered order, and the units that passed the shop's check go back on sale
   * (#401): on hand grows by them, and held stays, as for {@link #sendBack}. The others were written off. Allowed for a
   * consumed reservation, and repeatable: a reservation that came back changes nothing, and one that came back
   * undelivered answers not allowed.
   *
   * @param units one for each version of the reservation, each no more than it held
   * @throws IllegalArgumentException when {@code units} does not name each version of the reservation once, or
   *     names more units than it held, which only a mistake of the caller sends
   * @throws com.polluxkart.shared.ServiceException {@code reservation_not_found}
   */
  ReservationMove takeBack(ReservationId reservation, List<UnitsBack> units);
}
