package com.polluxkart.cart.api;

import com.polluxkart.shared.SkuId;

/**
 * What became of one {@link WantedLine} (#356).
 *
 * @param fewerInStock whether the cart now holds more of it than can be bought just now. Only for a line in the cart:
 *     the cart's own notice then says so, never with a number
 */
public record PutLine(SkuId sku, Outcome outcome, boolean fewerInStock) {

  /** Whether the line is in the cart now, and why not. */
  public enum Outcome {
    /** It went in, as a new line or with its quantity raised to the one asked. */
    PUT_IN,
    /** The cart held at least as many already, and kept its own quantity. */
    ALREADY_IN_CART,
    /** It is not on sale now. The cart did not change for it. */
    NOT_ON_SALE,
    /** Nothing of it can be bought now. The cart did not change for it. */
    OUT_OF_STOCK,
    /** The cart holds as many different versions as it may. */
    CART_FULL;

    /** Whether the cart holds the line now. */
    public boolean inCart() {
      return this == PUT_IN || this == ALREADY_IN_CART;
    }
  }
}
