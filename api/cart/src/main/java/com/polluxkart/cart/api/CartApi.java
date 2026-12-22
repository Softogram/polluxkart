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
}
