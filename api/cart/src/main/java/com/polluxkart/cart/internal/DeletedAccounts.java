package com.polluxkart.cart.internal;

import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.cart.internal.persistence.WishlistBook;
import com.polluxkart.identity.api.AccountDeleted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Forgets the cart and the wishlist of an account that is deleted (#167). A second delivery of the event finds
 * nothing, and changes nothing. Guest carts belong to a browser and stay.
 */
@Component
class DeletedAccounts {

  private final CartBook carts;
  private final WishlistBook wishlists;

  DeletedAccounts(CartBook carts, WishlistBook wishlists) {
    this.carts = carts;
    this.wishlists = wishlists;
  }

  @ApplicationModuleListener(id = "cart.delete_of_account")
  void on(AccountDeleted event) {
    carts.deleteOfAccount(event.userId().value());
    wishlists.deleteOf(event.userId().value());
  }
}
