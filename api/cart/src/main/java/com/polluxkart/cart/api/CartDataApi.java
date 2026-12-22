package com.polluxkart.cart.api;

import com.polluxkart.shared.UserId;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Cart's part of a shopper's copy of their data (#166): the cart, and the wishlist (#129). */
public interface CartDataApi {

  /**
   * The account's cart as it is now, the newest line first. A guest cart belongs to a browser and to nobody's
   * account, so it is never here.
   *
   * @return null when the account has no cart
   */
  @Nullable SavedCart cartOf(UserId user);

  /** The account's wishlist as it is now, the newest first. Empty when it has none. */
  List<SavedWish> wishlistOf(UserId user);
}
