package com.polluxkart.cart.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.cart.api.CartLine;
import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.util.List;
import org.springframework.stereotype.Service;

/** The lines of an account's cart for other services, read as the page of the cart reads them. */
@Service
class CartForOthers implements CartApi {

  private final CartBook book;

  CartForOthers(CartBook book) {
    this.book = book;
  }

  @Override
  public List<CartLine> linesOf(UserId account) {
    return book.ofAccount(account.value()).lines().stream()
        .map(line -> new CartLine(new SkuId(line.sku()), line.quantity()))
        .toList();
  }
}
