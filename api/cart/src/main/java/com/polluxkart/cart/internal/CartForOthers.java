package com.polluxkart.cart.internal;

import com.polluxkart.cart.api.CartApi;
import com.polluxkart.cart.api.CartLine;
import com.polluxkart.cart.internal.persistence.CartBook;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The lines of an account's cart for other services, read as the page of the cart reads them. */
@Service
class CartForOthers implements CartApi {

  private final CartBook book;
  private final TransactionTemplate transaction;
  private final Clock clock;

  CartForOthers(CartBook book, PlatformTransactionManager transactions, Clock clock) {
    this.book = book;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  @Override
  public List<CartLine> linesOf(UserId account) {
    return book.ofAccount(account.value()).lines().stream()
        .map(line -> new CartLine(new SkuId(line.sku()), line.quantity()))
        .toList();
  }

  @Override
  public void takeOut(UserId account, List<SkuId> skus) {
    // Under the cart's lock, as every change of a cart, so that it cannot meet another change of the same cart.
    transaction.executeWithoutResult(
        status ->
            book.holdOfAccount(account.value())
                .ifPresent(
                    cart -> {
                      boolean changed = false;
                      for (SkuId sku : skus) {
                        changed |= book.removeLine(cart, sku.value());
                      }
                      if (changed) {
                        book.touch(cart, clock.instant());
                      }
                    }));
  }
}
