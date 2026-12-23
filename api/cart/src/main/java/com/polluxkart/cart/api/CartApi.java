package com.polluxkart.cart.api;

import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.util.List;

/** What other services may ask the cart, such as checkout. */
public interface CartApi {

  /**
   * What the cart of an account holds now, the newest line first, with one query. Never a price: whoever asks
   * takes today's prices from catalog. It writes nothing, and a guest cart that waits to join the account's is not
   * in it: the browser's next request of the cart merges it (#126).
   *
   * @return no lines when the account has no cart, or an empty one
   */
  List<CartLine> linesOf(UserId account);

  /**
   * Takes these versions out of the account's cart, after an order of them was placed (#133). A version that the
   * cart no longer holds, or no cart at all, is fine, so a second call does no harm. A line of the same version that
   * the shopper added again meanwhile goes too, because a cart holds each version once.
   *
   * @param skus each version once
   */
  void takeOut(UserId account, List<SkuId> skus);

  /**
   * Puts these lines into the account's cart as far as the cart's rules allow, such as the lines of a past order that
   * its shopper buys again (#356). A line goes in when it is on sale and at least one unit can be bought now, in the
   * quantity asked; a line that the cart holds already keeps the larger quantity, so the same lines asked twice change
   * nothing the second time. Lines go in in the order asked until the cart holds as many versions as it may. The cart
   * remembers each price seen only to say when today's price differs, and is made when the account has none and a line
   * goes in. A guest cart that waits to join the account's joins at the browser's next read of the cart (#126).
   *
   * @param lines each version once, at most 50, each of 1 to 10
   * @return one for each line, in the same order
   * @throws IllegalArgumentException for lines that no cart can hold, before anything is asked
   */
  List<PutLine> putIn(UserId account, List<WantedLine> lines);
}
