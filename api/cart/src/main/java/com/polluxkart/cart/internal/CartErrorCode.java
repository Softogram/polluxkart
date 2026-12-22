package com.polluxkart.cart.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** What a shopper meets when the cart or the wishlist cannot do what they asked. Nothing changed then. */
public enum CartErrorCode implements ErrorCode {
  NOT_ON_SALE(ErrorCategory.FAILED_PRECONDITION, "This version is not on sale"),
  OUT_OF_STOCK(ErrorCategory.FAILED_PRECONDITION, "Nothing of this version can be bought now"),
  QUANTITY_LIMIT(
      ErrorCategory.FAILED_PRECONDITION, "A cart holds at most 10 of one version"),
  CART_FULL(ErrorCategory.FAILED_PRECONDITION, "A cart holds at most 50 different versions"),
  NOT_IN_CART(ErrorCategory.NOT_FOUND, "This version is not in the cart"),
  PRODUCT_NOT_ON_SALE(ErrorCategory.FAILED_PRECONDITION, "This product is not on sale"),
  WISHLIST_FULL(ErrorCategory.FAILED_PRECONDITION, "A wishlist holds at most 100 products");

  private final ErrorCategory category;
  private final String title;

  CartErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
